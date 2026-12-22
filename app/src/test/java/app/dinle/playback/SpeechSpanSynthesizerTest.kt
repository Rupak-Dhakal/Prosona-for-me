package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SpeechSpanSynthesizerTest {
    private val profile = EngineProfile(EngineKind.QUALITY, "q", numThreads = 2)
    private val params = SynthesisParams(BookLanguage.EN, voiceId = 0, speed = 1.1f)
    private val rate = 44_100
    private val gap = (rate * SpeechSpanSynthesizer.GAP_MS / 1000).toInt()
    private val host = FakeHost().apply { audioMs = 100 }
    private val clip = rate * 100 / 1000

    private suspend fun synth(vararg spans: SpeechSpan, cancelled: () -> Boolean = { false }) =
        SpeechSpanSynthesizer.synthesize(host, profile, params, spans.toList(), rate, isCancelled = cancelled)

    @Test
    fun eachSpanIsOneCallOnTheSameProfileWithOnlyTheSpeakerChanged() = runTest {
        synth(SpeechSpan("Hello,", 5), SpeechSpan("he said.", 0))
        assertEquals(listOf("Hello," to params.copy(voiceId = 5), "he said." to params.copy(voiceId = 0)), host.synthesized)
        assertEquals(profile, host.lastProfile)
        assertTrue("never loads a model", host.acquired.isEmpty())
    }

    @Test
    fun buffersAreJoinedWholeWithAGapAtEachVoiceChange() = runTest {
        val pcm = synth(SpeechSpan("A", 5), SpeechSpan("b", 0), SpeechSpan("C", 7))!!
        assertEquals(3 * clip + 2 * gap, pcm.size)
    }

    @Test
    fun everySpanGetsTheRunsSpeedStepsAndLanguage() = runTest {
        synth(SpeechSpan("Ophelia.", 0, isSpeakerCue = true, pauseAfter = true), SpeechSpan("No more but so?", 4), SpeechSpan("x", 9))
        assertEquals(listOf(params.copy(voiceId = 0), params.copy(voiceId = 4), params.copy(voiceId = 9)), host.synthesized.map { it.second })
    }

    @Test
    fun aSpokenCueIsFollowedByASentencePauseNotABreath() = runTest {
        val pause = rate * GapPolicy.SENTENCE_MS / 1000
        val pcm = synth(SpeechSpan("Ophelia.", 0, isSpeakerCue = true, pauseAfter = true), SpeechSpan("No more but so?", 4))!!
        assertEquals(2 * clip + pause, pcm.size)
    }

    @Test
    fun theSentencePauseFollowsTheUsersPauseScaleAndAlsoHoldsInOneVoice() = runTest {
        val pcm = SpeechSpanSynthesizer.synthesize(
            host, profile, params, listOf(SpeechSpan("Ophelia.", 4, pauseAfter = true), SpeechSpan("Good.", 4)), rate, pauseScale = 1.5f,
        ) { false }!!
        assertEquals(2 * clip + rate * (GapPolicy.SENTENCE_MS * 3 / 2) / 1000, pcm.size)
    }

    @Test
    fun noGapBetweenTwoSpansInTheSameVoice() = runTest {
        val pcm = synth(SpeechSpan("A", 5), SpeechSpan("B", 5))!!
        assertEquals(2 * clip, pcm.size)
    }

    @Test
    fun theLastSpansTailIsKept() = runTest {
        host.audioMs = 537
        val pcm = synth(SpeechSpan("Gel,", 3), SpeechSpan("vardı.", 8))!!
        val one = rate * 537 / 1000
        assertEquals(2 * one + gap, pcm.size) // every sample of "vardı." is there
    }

    @Test
    fun anEmptyPlanIsSilence() = runTest {
        assertEquals(0, synth()!!.size)
        assertTrue(host.synthesized.isEmpty())
    }

    @Test
    fun aCancelledSpanCancelsTheSentence() = runTest {
        host.blockFrom = 1
        host.gate = CompletableDeferred()
        var restarted = false
        val result = async { synth(SpeechSpan("A", 5), SpeechSpan("B", 0), SpeechSpan("C", 5)) { restarted } }
        runCurrent()
        restarted = true // while B is in the engine, which finishes it all the same
        host.gate.complete(Unit)
        assertNull(result.await())
        assertEquals(1, host.cancelledCalls)
        assertEquals("C never synthesized", listOf("A"), host.synthesized.map { it.first })
    }

    // ---- v1.7.1 comma breaths inside a span ------------------------------------------------------------------------

    @Test
    fun aLongLineBreathesInsideItsSpanAndKeepsTheVoiceChangeGapAtTheBoundary() = runTest {
        val line = SpeechSpan(
            "\"I have been waiting for you all morning, and you never even bothered to call me.\"", 7,
            clauses = listOf("\"I have been waiting for you all morning,", "and you never even bothered to call me.\""),
        )
        val pcm = SpeechSpanSynthesizer.synthesize(
            host, profile, params, listOf(line, SpeechSpan("she said quietly.", 0)), rate, commaPauseMs = 180,
        ) { false }!!
        assertEquals(
            listOf(
                "\"I have been waiting for you all morning," to params.copy(voiceId = 7),
                "and you never even bothered to call me.\"" to params.copy(voiceId = 7),
                "she said quietly." to params.copy(voiceId = 0),
            ),
            host.synthesized,
        )
        val breath = rate * 180 / 1000
        // One comma breath inside the line, then exactly the 55 ms voice-change gap: nothing extra at the boundary.
        assertEquals(3 * clip + breath + gap, pcm.size)
        assertTrue("inner breath", (clip until clip + breath).all { pcm[it] == 0.toShort() })
        assertTrue("boundary gap", (2 * clip + breath until 2 * clip + breath + gap).all { pcm[it] == 0.toShort() })
    }

    @Test
    fun aSentencePauseAfterASpanIsNotStackedWithACommaBreath() = runTest {
        val pause = rate * GapPolicy.SENTENCE_MS / 1000
        val spans = listOf(
            SpeechSpan("Ophelia.", 4, isSpeakerCue = true, pauseAfter = true),
            SpeechSpan("long clause one, long clause two.", 4, clauses = listOf("long clause one,", "long clause two.")),
        )
        val pcm = SpeechSpanSynthesizer.synthesize(host, profile, params, spans, rate, commaPauseMs = 120) { false }!!
        assertEquals(3 * clip + pause + rate * 120 / 1000, pcm.size)
    }

    @Test
    fun withNoPlannedBreathEachSpanIsOneCallWithItsWholeText() = runTest {
        val line = SpeechSpan("whole line.", 7, clauses = listOf("whole,", "line."))
        val pcm = SpeechSpanSynthesizer.synthesize(host, profile, params, listOf(line), rate) { false }!!
        assertEquals(listOf("whole line." to params.copy(voiceId = 7)), host.synthesized)
        assertEquals(clip, pcm.size)
    }

    @Test
    fun aRestartBetweenTheClausesOfASpanCancelsTheSentence() = runTest {
        val spans = listOf(SpeechSpan("x", 7, clauses = listOf("one,", "two.")), SpeechSpan("narration.", 0))
        // The epoch moves on once the first clause is made: neither the second clause nor the next span is asked for.
        val pcm = SpeechSpanSynthesizer.synthesize(host, profile, params, spans, rate, commaPauseMs = 180) {
            host.synthesized.isNotEmpty()
        }
        assertNull(pcm)
        assertEquals(listOf("one,"), host.synthesized.map { it.first })
    }
}
