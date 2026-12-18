package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoicedRange
import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlan
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.prosody.SegmentContext
import app.dinle.core.tts.EngineKind
import app.dinle.data.Settings
import app.dinle.data.cast.CastStamp
import app.dinle.data.cast.PlaybackCast
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.1 intra-sentence comma breathing through the real PlaybackEngine and SynthesisPipeline: Sona (QUALITY and
 * ECO) and Persona read a qualifying sentence clause by clause with exactly `commaPauseMs` of silence between, the
 * trailing pause still comes once from the chunk, the ring keys the breath, and a restart stops between clauses.
 *
 * Chapter 0: s0 breathes once, s1 is short, s2 breathes twice, s3 has no comma.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CommaBreathPlaybackTest {
    private val host = FakeHost()
    private val sink = FakeSink()
    private var settings = Settings(engine = EngineKind.QUALITY)
    private var governor: ResourceGovernor? = null

    private val hamlet = "And then it started, like a guilty thing upon a fearful summons."
    private val short = "Well, I think so."
    private val walk = "We crossed the frozen northern river, climbed the steep and rocky hill, and rested in the shadow of the ruined tower."
    private val fog = "The fog lay thick over the quiet street."

    private fun chapterOf(vararg paragraphs: String): ChapterText =
        BookIndexer.assemble(0, paragraphs.map { RawBlock(BlockKind.PARAGRAPH, it) }, BookLanguage.EN)

    private var chapter = chapterOf(hamlet, short, walk, fog)
    private val id = BookId("0123456789abcdef")
    private val book: Book get() = Book(id, "B", null, BookLanguage.EN, listOf(Chapter(0, "c", "C", chapter.text.length, 0)), null, 1)

    private fun TestScope.engine(cast: CastVoicing = CastVoicing.NONE): PlaybackEngine {
        val clock = { testScheduler.currentTime }
        host.clock = clock
        return PlaybackEngine(
            scope = backgroundScope,
            host = host,
            sink = sink,
            findBook = { if (it == id) book else null },
            chapterText = { _, _ -> chapter },
            settings = { settings },
            installedModels = { FakeBook.models },
            positions = FakePositions(),
            saveEngineChoice = {},
            clock = clock,
            governor = ResourceGovernor(clock).also { governor = it },
            cast = cast,
        )
    }

    private fun plan(segment: Int, preset: ProsodyPreset = ProsodyPreset.CALM, pauseScale: Float = 1f): ProsodyPlan =
        ProsodyPlanner.plan(SegmentContext.of(chapter, segment), BookLanguage.EN, preset, 1f, pauseScale)

    private fun chunkOf(segment: Int): PcmChunk = sink.offered.last { it.ref == SegmentRef(0, segment) }

    private val texts: List<String> get() = host.synthesized.map { it.first }

    private fun clip(rate: Int = 44_100): Int = rate * host.audioMs / 1000

    private fun breath(ms: Int, rate: Int = 44_100): Int = rate * ms / 1000

    // ---- Sona ------------------------------------------------------------------------------------------------------

    @Test
    fun sonaReadsEachClauseApartWithTheExactBreathAndOneTrailingPause() = runTest {
        settings = settings.copy(prosodyPreset = ProsodyPreset.NATURAL)
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(
            listOf(
                "And then it started,", "like a guilty thing upon a fearful summons.",
                short,
                "We crossed the frozen northern river,", "climbed the steep and rocky hill,",
                "and rested in the shadow of the ruined tower.",
                fog,
            ),
            texts,
        )
        host.synthesized.forEach { assertEquals("one planned tempo for every clause", 0.96f, it.second.speed, 1e-6f) }
        // NATURAL at 1.0x and pause scale 1.0: 180 ms = 7,938 frames at 44.1 kHz, once per comma breath.
        assertEquals(2 * clip() + breath(180), chunkOf(0).pcm.size)
        assertEquals(3 * clip() + 2 * breath(180), chunkOf(2).pcm.size)
        assertTrue("the breath is silence", (clip() until clip() + breath(180)).all { chunkOf(0).pcm[it] == 0.toShort() })
        // The trailing pause is the planned one, on the chunk, never inside the buffer.
        for (s in 0..3) assertEquals("segment $s", plan(s, ProsodyPreset.NATURAL).trailingPauseMs, chunkOf(s).gapMs)
    }

    @Test
    fun aShortSentenceOrOneWithoutACommaIsOneCallWithItsStoredSpeakText() = runTest {
        val engine = engine()
        engine.play(id, SegmentRef(0, 1))
        runCurrent()
        assertEquals(chapter.segments[1].speakText, texts[0])
        assertEquals(chapter.segments[3].speakText, texts.last())
        assertEquals(clip(), chunkOf(1).pcm.size)
        assertEquals(clip(), chunkOf(3).pcm.size)
    }

    @Test
    fun ecoBreathesTooAtItsOwnRate() = runTest {
        settings = Settings(engine = EngineKind.ECO)
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(22_050, sink.sampleRate)
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summons."), texts.take(2))
        assertEquals(2 * clip(22_050) + breath(240, 22_050), chunkOf(0).pcm.size) // CALM: 240 ms = 5,292 frames
    }

    @Test
    fun theGovernorCountsTheBreathOnceInsideTheBufferAndThePauseOnceOnTheChunk() = runTest {
        host.audioMs = 2_000
        host.synthMs = 1_000
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        advanceTimeBy(20_000)
        runCurrent()
        assertEquals(4, sink.offered.size)
        val addedMs = (0..3).map { s -> chunkOf(s).pcm.size * 1000L / 44_100 + chunkOf(s).gapMs }
        assertEquals(3 * 2_000L + 2 * 240 + chunkOf(2).gapMs, addedMs[2])
        // s0 primes the run and is not timed; s1 is one call, s2 three, s3 one.
        assertEquals(5 * 1_000.0 / (addedMs[1] + addedMs[2] + addedMs[3]), governor!!.effectiveRtf()!!, 1e-9)
    }

    // ---- the ring --------------------------------------------------------------------------------------------------

    @Test
    fun aPresetChangeResynthesizesTheBreathAtTheNewLengthWithoutAReload() = runTest {
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext() // hearing s0, made at CALM: 240 ms breath
        runCurrent()
        val profiles = host.acquired.distinct()
        host.synthesized.clear()

        engine.setProsody(ProsodyPreset.BRISK, pauseScale = 1f)
        runCurrent()
        assertEquals(SegmentRef(0, 0), sink.queue.first().ref)
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summons."), texts.take(2))
        assertEquals(2 * clip() + breath(120), sink.queue.first().pcm.size) // BRISK: 120 ms
        assertEquals("the same model, never reloaded", profiles, host.acquired.distinct())
        assertEquals(0, host.releases)
    }

    @Test
    fun aPauseScaleChangeMissesOnlyTheSentencesThatBreathe() = runTest {
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        val profiles = host.acquired.distinct()
        host.synthesized.clear()

        engine.setProsody(ProsodyPreset.CALM, pauseScale = 2.0f)
        runCurrent()
        // Same tempo: s1 and s3 come from the ring; s0 and s2 hold a breath, so they are made again with the new one.
        assertEquals(
            listOf(
                "And then it started,", "like a guilty thing upon a fearful summons.",
                "We crossed the frozen northern river,", "climbed the steep and rocky hill,",
                "and rested in the shadow of the ruined tower.",
            ),
            texts,
        )
        assertEquals(2 * clip() + breath(480), sink.queue.first().pcm.size) // 240 ms × 2.0, once
        assertEquals(plan(0, pauseScale = 2.0f).trailingPauseMs, sink.queue.first().gapMs)
        assertEquals(profiles, host.acquired.distinct())
        assertEquals(0, host.releases)
    }

    @Test
    fun anUnchangedSettingReplaysTheBreathingSentenceFromTheRing() = runTest {
        val engine = engine()
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        host.synthesized.clear()
        engine.skip(-1) // ◀ sentence at the first one: restarts s0 with identical settings
        runCurrent()
        assertTrue("s0 came from the ring: ${host.synthesized}", texts.none { it.startsWith("And then") })
        assertEquals(2 * clip() + breath(240), sink.queue.first().pcm.size)
    }

    // ---- cancellation ----------------------------------------------------------------------------------------------

    @Test
    fun aSkipDuringASentenceStopsBeforeItsRemainingClauses() = runTest {
        host.blockFrom = 1 // the second clause of s2 waits in the engine
        val engine = engine()
        engine.play(id, SegmentRef(0, 2))
        runCurrent()
        assertEquals(listOf("We crossed the frozen northern river,"), texts)

        engine.skip(+1)
        advanceTimeBy(50) // the waiting call sees the new epoch at its next poll
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        host.gate.complete(Unit) // s3 (also waiting in the engine) may now finish
        advanceTimeBy(50)
        runCurrent()
        assertEquals(listOf("We crossed the frozen northern river,", fog), texts)
        assertTrue(sink.offered.none { it.ref == SegmentRef(0, 2) })
    }

    @Test
    fun stopDuringASentenceSynthesizesNothingMore() = runTest {
        host.blockFrom = 1
        val engine = engine()
        engine.play(id, SegmentRef(0, 2))
        runCurrent()
        engine.stop()
        advanceTimeBy(50)
        runCurrent()
        host.gate.complete(Unit)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("We crossed the frozen northern river,"), texts)
        assertTrue(sink.offered.isEmpty())
    }

    // ---- Persona ---------------------------------------------------------------------------------------------------

    @Test
    fun personaBreathesInsideALongLineAndKeepsTheVoiceChangeGapAtItsBoundary() = runTest {
        val line = "“I have been waiting for you all morning, and you never even bothered to call me,”"
        chapter = chapterOf("$line she said quietly to the old man.", fog)
        val start = chapter.text.indexOf(line)
        val ranges = mapOf(SegmentRef(0, 0) to listOf(VoicedRange(start, start + line.length, 7, false)))
        val planner = CastPlanner(
            load = { _, _ -> PlaybackCast(VoiceCastMode.INHERIT, null, null, ranges) },
            stamp = { CastStamp("INHERIT", null, 1, 1L) },
            generation = { 0L },
            defaults = { CastDefaults(VoiceCastMode.MULTI_VOICE, skipCues = false) },
            speech = SpeechPrep.STORED,
        )
        val engine = engine(cast = planner)
        engine.play(id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(
            listOf(
                "\"I have been waiting for you all morning," to 7,
                // The line's last clause is closed like any character's line read alone (device fix 7).
                "and you never even bothered to call me.\"" to 7,
                "she said quietly to the old man." to 0,
                fog to 0,
            ),
            host.synthesized.map { it.first to it.second.voiceId },
        )
        val gap = (44_100 * SpeechSpanSynthesizer.GAP_MS / 1000).toInt()
        // Breath inside the line, the 55 ms voice-change breath at the boundary, and no comma breath added there.
        assertEquals(3 * clip() + breath(240) + gap, chunkOf(0).pcm.size)
        assertEquals(plan(0).trailingPauseMs, chunkOf(0).gapMs)
    }
}
