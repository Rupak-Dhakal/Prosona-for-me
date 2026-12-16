package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlan
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.prosody.SegmentContext
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackStatus
import app.dinle.data.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec v3 §6 through the real PlaybackEngine and SynthesisPipeline: tempo and trailing pause are planned once per
 * segment by :core's ProsodyPlanner, the engine gets `plan.ttsSpeed`, the sink gets `plan.trailingPauseMs`.
 * FakeBook segments pair up into paragraphs, so in a 4-segment chapter: s0 sentence, s1 paragraph, s2 sentence,
 * s3 the chapter's end (a section boundary).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProsodyPlaybackTest {
    private val host = FakeHost()
    private val sink = FakeSink()
    private val positions = FakePositions()
    private var settings = Settings(engine = EngineKind.QUALITY)
    private var governor: ResourceGovernor? = null
    private lateinit var chapters: (Int) -> ChapterText

    private fun TestScope.engine(vararg segmentCounts: Int): PlaybackEngine {
        val (book, texts) = FakeBook.book(*segmentCounts)
        chapters = texts
        val clock = { testScheduler.currentTime }
        host.clock = clock
        return PlaybackEngine(
            scope = backgroundScope,
            host = host,
            sink = sink,
            findBook = { if (it == book.id) book else null },
            chapterText = { _, i -> texts(i) },
            settings = { settings },
            installedModels = { FakeBook.models },
            positions = positions,
            saveEngineChoice = {},
            clock = clock,
            governor = ResourceGovernor(clock).also { governor = it },
        )
    }

    private fun plan(segment: Int, preset: ProsodyPreset = ProsodyPreset.CALM, speed: Float = 1f, pauseScale: Float = 1f): ProsodyPlan =
        ProsodyPlanner.plan(SegmentContext.of(chapters(0), segment), BookLanguage.EN, preset, speed, pauseScale)

    private fun gapOf(segment: Int): Int = sink.offered.single { it.ref == SegmentRef(0, segment) }.gapMs

    private fun assertBand(expectedMs: Int, actualMs: Int) {
        val lo = Math.floor(expectedMs * 0.92).toInt()
        val hi = Math.ceil(expectedMs * 1.08).toInt()
        assertTrue("$actualMs ms outside $expectedMs ±8%", actualMs in lo..hi)
    }

    @Test
    fun byDefaultEverySentenceIsSynthesizedAtTheCalmTempo() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(4, host.synthesized.size)
        host.synthesized.forEach { assertEquals(0.90f, it.second.speed, 1e-6f) } // 1.0x × CALM's 0.90
    }

    @Test
    fun thePresetAndTheUserSpeedSetTheTempoTheEngineIsGiven() = runTest {
        settings = settings.copy(prosodyPreset = ProsodyPreset.NATURAL, speed = 1.25f)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        host.synthesized.forEach { assertEquals(1.20f, it.second.speed, 1e-6f) } // 1.25 × 0.96
    }

    @Test
    fun briskAtOneXIsTheOldNaturalSpeed() = runTest {
        settings = settings.copy(prosodyPreset = ProsodyPreset.BRISK)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        host.synthesized.forEach { assertEquals(1.05f, it.second.speed, 1e-6f) }
    }

    @Test
    fun ecoIsGivenThePlannedTempoToo() = runTest {
        settings = Settings(engine = EngineKind.ECO)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(22_050, sink.sampleRate)
        host.synthesized.forEach { assertEquals(0.90f, it.second.speed, 1e-6f) }
    }

    @Test
    fun eachChunkCarriesItsOwnPlannedTrailingPause() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        for (s in 0..3) assertEquals("segment $s", plan(s).trailingPauseMs, gapOf(s))
        assertBand(400, gapOf(0)) // CALM sentence
        assertBand(820, gapOf(1)) // CALM paragraph
        assertBand(400, gapOf(2))
        assertBand(1050, gapOf(3)) // the chapter's last sentence: a section break
    }

    @Test
    fun thePauseScaleIsAppliedOnceInThePlanAndNowhereElse() = runTest {
        settings = settings.copy(pauseScale = 2.0f)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        for (s in 0..3) assertEquals(plan(s, pauseScale = 2.0f).trailingPauseMs, gapOf(s))
        assertBand(1640, gapOf(1)) // 820 × 2, not × 4
        // The sink turns those milliseconds into frames with no scale of its own.
        assertEquals(GapPolicy.framesFor(gapOf(1), 44_100), Math.round(gapOf(1) * 44.1).toInt())
    }

    @Test
    fun aFasterUserSpeedShortensThePauseOnceAndSpeedsTheVoiceOnce() = runTest {
        settings = settings.copy(speed = 2.0f)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        host.synthesized.forEach { assertEquals(1.80f, it.second.speed, 1e-6f) } // 2.0 × 0.90
        assertEquals(plan(1, speed = 2.0f).trailingPauseMs, gapOf(1))
        assertBand(410, gapOf(1)) // 820 / 2
    }

    @Test
    fun theGovernorCountsEachSegmentsPlannedPauseAsBufferItAdded() = runTest {
        host.audioMs = 2_000
        host.synthMs = 1_000
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(6, sink.offered.size)
        // The first timed segment of a run is warm-up and not in the window; the other five are.
        val added = (1..5).sumOf { 2_000L + gapOf(it) }
        assertEquals(5 * 1_000.0 / added, governor!!.effectiveRtf()!!, 1e-9)
    }

    @Test
    fun theHighlightAndThePositionStayOnASentenceThroughItsTrailingPause() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // s1 is heard; its 820 ms pause follows, and s2's first frame has not been reached
        runCurrent()
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        val s1 = chapters(0).segments[1].start
        assertEquals(s1, positions.saved.last().charOffset)
        assertEquals(PlaybackStatus.PLAYING, engine.state.value.status)
    }

    @Test
    fun skippingDuringTheTrailingPauseMovesFromTheSentenceJustHeard() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // in s1's pause
        runCurrent()
        engine.skip(+1) // a Bluetooth "next" lands on s2, not s3
        runCurrent()
        assertEquals(SegmentRef(0, 2), engine.state.value.current)
        assertEquals(SegmentRef(0, 2), sink.queue.first().ref)
        engine.skip(-1) // and "previous" goes back to s1
        runCurrent()
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
    }

    @Test
    fun pausingInTheTrailingPauseResumesOnThatSentence() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // in s1's pause
        runCurrent()
        engine.pause()
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.state.value.status)
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        engine.resume()
        runCurrent()
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        assertEquals(chapters(0).segments[1].start, positions.saved.last().charOffset)
    }
}
