package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7.1: clause preparation, the exact breath frames between clause buffers, the one-call fast path, cancellation. */
@OptIn(ExperimentalCoroutinesApi::class)
class CommaBreathStitcherTest {
    private val profile = EngineProfile(EngineKind.QUALITY, "q", numThreads = 2)
    private val params = SynthesisParams(BookLanguage.EN, voiceId = 3, speed = 0.96f)
    private val rate = 44_100
    private val host = FakeHost().apply { audioMs = 100 }
    private val clip = rate * 100 / 1000

    private suspend fun speak(
        clauses: List<String>,
        commaPauseMs: Int = 180,
        text: String = clauses.joinToString(" "),
        cancelled: () -> Boolean = { false },
    ) = CommaBreathStitcher.speak(host, profile, params, text, clauses, rate, commaPauseMs, cancelled)

    @Test
    fun breathFramesAreSampleRateTimesMillisecondsOverAThousand() {
        assertEquals(10_584, CommaBreathStitcher.breathFrames(240, 44_100))
        assertEquals(7_938, CommaBreathStitcher.breathFrames(180, 44_100))
        assertEquals(2_646, CommaBreathStitcher.breathFrames(120, 22_050))
        assertEquals(6_041, CommaBreathStitcher.breathFrames(137, 44_100)) // 6,041.7: rounded down
        assertEquals(0, CommaBreathStitcher.breathFrames(0, 44_100))
        assertEquals(0, CommaBreathStitcher.breathFrames(-5, 44_100))
    }

    @Test
    fun eachClauseIsOneCallOnTheSameProfileAndParamsJoinedByExactSilence() = runTest {
        val pcm = speak(listOf("And then it started,", "like a guilty thing upon a fearful summons."))!!
        assertEquals(listOf("And then it started," to params, "like a guilty thing upon a fearful summons." to params), host.synthesized)
        assertEquals(profile, host.lastProfile)
        assertTrue("never loads a model", host.acquired.isEmpty())
        val breath = rate * 180 / 1000
        assertEquals(2 * clip + breath, pcm.size)
        assertTrue("the breath is silence", (clip until clip + breath).all { pcm[it] == 0.toShort() })
    }

    @Test
    fun threeClausesGetTwoBreaths() = runTest {
        val pcm = speak(listOf("One long clause here,", "a second long clause,", "and the third one."), commaPauseMs = 240)!!
        assertEquals(3, host.synthesized.size)
        assertEquals(3 * clip + 2 * CommaBreathStitcher.breathFrames(240, rate), pcm.size)
    }

    @Test
    fun noBreathPlannedReadsTheWholeTextInOneCall() = runTest {
        val pcm = speak(listOf("And then it started,", "like a guilty thing."), commaPauseMs = 0, text = "WHOLE")!!
        assertEquals(listOf("WHOLE" to params), host.synthesized)
        assertEquals(clip, pcm.size)
    }

    @Test
    fun oneClauseOrNoneReadsTheWholeTextInOneCall() = runTest {
        speak(emptyList(), text = "Well, I think so.")
        speak(listOf("Only one."), text = "Only one.")
        assertEquals(listOf("Well, I think so.", "Only one."), host.synthesized.map { it.first })
    }

    @Test
    fun aClauseWithNoAudioAddsNoBreath() = runTest {
        val silentHost = object : EngineHost by host {
            override suspend fun synthesize(
                profile: EngineProfile,
                text: String,
                params: SynthesisParams,
                isCancelled: () -> Boolean,
            ): ShortArray? = if (text == "silent,") ShortArray(0) else host.synthesize(profile, text, params, isCancelled)
        }
        val pcm = CommaBreathStitcher.speak(silentHost, profile, params, "x", listOf("first,", "silent,", "last."), rate, 180) { false }!!
        assertEquals(2 * clip + CommaBreathStitcher.breathFrames(180, rate), pcm.size)
    }

    @Test
    fun aRestartBetweenClausesStopsBeforeTheNextOne() = runTest {
        var calls = 0
        val countingHost = object : EngineHost by host {
            override suspend fun synthesize(
                profile: EngineProfile,
                text: String,
                params: SynthesisParams,
                isCancelled: () -> Boolean,
            ): ShortArray? = host.synthesize(profile, text, params, isCancelled).also { calls++ }
        }
        // The epoch moves on while clause one is synthesized: clauses two and three are never asked for.
        val pcm = CommaBreathStitcher.speak(countingHost, profile, params, "x", listOf("one,", "two,", "three."), rate, 180) { calls >= 1 }
        assertNull(pcm)
        assertEquals(listOf("one,"), host.synthesized.map { it.first })
    }

    @Test
    fun aCancelledClauseCancelsTheSentence() = runTest {
        host.blockFrom = 1
        host.gate = CompletableDeferred()
        var restarted = false
        val result = async { speak(listOf("one,", "two,", "three.")) { restarted } }
        runCurrent()
        assertEquals(listOf("one,"), host.synthesized.map { it.first }) // clause two is waiting in the engine
        restarted = true
        testScheduler.advanceUntilIdle()
        assertEquals("the running call is not interrupted", 0, host.cancelledCalls)
        host.gate.complete(Unit)
        assertNull(result.await())
        assertEquals(1, host.cancelledCalls)
        assertEquals("clause three never synthesized", listOf("one,"), host.synthesized.map { it.first })
    }

    @Test
    fun aCancelledCoroutineStopsBeforeTheNextClause() = runTest {
        val job = async {
            val self = coroutineContext.job
            // Stop or Seek cancels the producer while clause one is in the engine (blocking native code finishes it).
            val cancellingHost = object : EngineHost by host {
                override suspend fun synthesize(
                    profile: EngineProfile,
                    text: String,
                    params: SynthesisParams,
                    isCancelled: () -> Boolean,
                ): ShortArray? = host.synthesize(profile, text, params, isCancelled).also { self.cancel() }
            }
            CommaBreathStitcher.speak(cancellingHost, profile, params, "x", listOf("one,", "two."), rate, 180) { false }
        }
        testScheduler.advanceUntilIdle()
        assertTrue(job.isCancelled)
        assertEquals(listOf("one,"), host.synthesized.map { it.first })
    }

    @Test
    fun prepareCutsOnDisplayTextAndPreparesEachClause() = runTest {
        val display = "And then it started, like a guilty thing upon a fearful summons."
        val asked = mutableListOf<String>()
        val clauses = CommaBreathStitcher.prepare(display, BookLanguage.EN) { a, b -> display.substring(a, b).also { asked += it }.uppercase() }
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summons."), asked)
        assertEquals(listOf("AND THEN IT STARTED,", "LIKE A GUILTY THING UPON A FEARFUL SUMMONS."), clauses)
    }

    @Test
    fun prepareIsEmptyWhenTheTextIsReadInOnePiece() = runTest {
        var asked = 0
        assertEquals(emptyList<String>(), CommaBreathStitcher.prepare("Well, I think so.", BookLanguage.EN) { _, _ -> asked++; "x" })
        val dash = "The old house — built long before the war — stood silent on the hill."
        assertEquals(emptyList<String>(), CommaBreathStitcher.prepare(dash, BookLanguage.EN) { _, _ -> asked++; "x" })
        assertEquals("no clause is prepared for a sentence read whole", 0, asked)
        // A clause left with nothing to say (a rule that deletes it) leaves one clause: read whole too.
        val display = "And then it started, like a guilty thing upon a fearful summons."
        assertEquals(emptyList<String>(), CommaBreathStitcher.prepare(display, BookLanguage.EN) { a, _ -> if (a == 0) " " else "rest" })
    }
}
