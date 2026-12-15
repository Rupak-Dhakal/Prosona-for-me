package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoicedRange
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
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

/** v1.5.0 spec §3.3 through the real PlaybackEngine and SynthesisPipeline: speaker switches, gaps, ECO, restarts. */
@OptIn(ExperimentalCoroutinesApi::class)
class MultiVoicePlaybackTest {
    private val host = FakeHost()
    private val sink = FakeSink()
    private var settings = Settings(engine = EngineKind.QUALITY)
    private val requests = mutableListOf<CastRequest>()
    private lateinit var chapters: (Int) -> ChapterText
    private val savedEngines = mutableListOf<EngineKind>()
    private var governor: ResourceGovernor? = null

    /** Sentence 1 of chapter 0 has a speaker: "c0s1." is read as two spans, the second in the narrator's voice. */
    private var plans: (CastRequest) -> List<SpeechSpan>? = { r ->
        if (r.ref == SegmentRef(0, 1)) listOf(SpeechSpan("quote", 5), SpeechSpan("he said", r.narratorVoice)) else null
    }

    private fun TestScope.engine(vararg segmentCounts: Int, cast: CastVoicing = CastVoicing { r -> requests += r; plans(r) }): PlaybackEngine {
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
            positions = FakePositions(),
            saveEngineChoice = { savedEngines += it },
            clock = clock,
            governor = ResourceGovernor(clock).also { governor = it },
            cast = cast,
        )
    }

    @Test
    fun aSpeakerSentenceIsReadSpanBySpanOnTheOneLoadedEngine() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(listOf("c0s0.", "quote", "he said", "c0s2.", "c0s3."), host.synthesized.map { it.first })
        assertEquals(listOf(0, 5, 0, 0, 0), host.synthesized.map { it.second.voiceId })
        // One profile for every speaker; acquire() runs exactly as often as on the single-voice path (prepare + run).
        assertEquals(1, host.acquired.distinct().size)
        assertEquals(2, host.acquired.size)
    }

    @Test
    fun everySpanIsReadAtTheSameSpeedAsTheSingleVoiceSentencesAroundIt() = runTest {
        settings = settings.copy(speed = 1.3f)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val calls = host.synthesized.map { it.second }
        assertEquals(5, calls.size)
        // Speed, steps and language are the run's for the cue, the line and the plain sentences alike.
        assertEquals(1, calls.map { it.copy(voiceId = 0) }.distinct().size)
        assertEquals(1.17f, calls.first().speed, 1e-6f) // spec v3: 1.3x × CALM's 0.90, planned once
    }

    @Test
    fun speakerSpansGetThePlannedTempoAndKeepTheirInnerPauseWhileTheSentenceGetsItsTrailingPauseOnce() = runTest {
        settings = settings.copy(prosodyPreset = ProsodyPreset.NATURAL, pauseScale = 2.0f)
        // A spoken cue, its sentence pause, then the line: device fix 7's inner pause.
        plans = { r ->
            if (r.ref == SegmentRef(0, 1)) listOf(SpeechSpan("OPHELIA.", 0, isSpeakerCue = true, pauseAfter = true), SpeechSpan("line", 5)) else null
        }
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        host.synthesized.forEach { assertEquals(0.96f, it.second.speed, 1e-6f) } // cue, line and plain sentences alike

        val clip = 44_100 * host.audioMs / 1000
        val inner = 44_100 * (GapPolicy.SENTENCE_MS * 2) / 1000 // 180 ms × pauseScale 2.0, as before spec v3
        val chunk = sink.offered.single { it.ref == SegmentRef(0, 1) }
        assertEquals(2 * clip + inner, chunk.pcm.size) // the buffer holds no trailing pause...
        val planned = ProsodyPlanner.plan(SegmentContext.of(chapters(0), 1), BookLanguage.EN, ProsodyPreset.NATURAL, 1f, 2.0f)
        assertEquals(planned.trailingPauseMs, chunk.gapMs) // ...the sink adds the planned one, once
        assertTrue(chunk.gapMs in 1177..1383) // NATURAL paragraph 640 ms × 2.0 ±8%
    }

    @Test
    fun theSingleVoicePathAcquiresAsOftenAsTheMultiVoiceOne() = runTest {
        val engine = engine(4, cast = CastVoicing.NONE)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(2, host.acquired.size)
    }

    @Test
    fun theSpeakerSentenceCarriesBothBuffersAndOneGap() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val clip = 44_100 * host.audioMs / 1000
        val gap = (44_100 * SpeechSpanSynthesizer.GAP_MS / 1000).toInt()
        val chunk = sink.offered.single { it.ref == SegmentRef(0, 1) }
        assertEquals(2 * clip + gap, chunk.pcm.size)
        assertEquals(clip, sink.offered.single { it.ref == SegmentRef(0, 2) }.pcm.size)
    }

    @Test
    fun withNoPlanEverySentenceIsSynthesizedExactlyAsBefore() = runTest {
        val engine = engine(4, cast = CastVoicing.NONE)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val single = host.synthesized.toList()
        assertEquals(listOf("c0s0.", "c0s1.", "c0s2.", "c0s3."), single.map { it.first })
        assertTrue(single.all { it.second == single.first().second })
    }

    @Test
    fun ecoNeverAsksForAPlan() = runTest {
        settings = Settings(engine = EngineKind.ECO)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(listOf("c0s0.", "c0s1.", "c0s2.", "c0s3."), host.synthesized.map { it.first })
    }

    @Test
    fun anEmptyPlanIsASilentButHighlightedSentence() = runTest {
        plans = { r -> if (r.ref == SegmentRef(0, 1)) emptyList() else null }
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(0, sink.offered.single { it.ref == SegmentRef(0, 1) }.pcm.size)
        assertTrue(host.synthesized.none { it.first == "c0s1." })
    }

    @Test
    fun aCastChangeRestartsTheCurrentSentenceAndIsHeardAtOnce() = runTest {
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // hearing "c0s1." (the speaker sentence)
        runCurrent()
        host.synthesized.clear()
        plans = { r -> if (r.ref == SegmentRef(0, 1)) listOf(SpeechSpan("quote", 8), SpeechSpan("he said", 0)) else null }

        engine.castChanged()
        runCurrent()

        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertEquals("quote" to 8, host.synthesized.first().let { it.first to it.second.voiceId }) // not the old ring entry
        assertEquals(1, host.acquired.distinct().size) // the same model, never another
    }

    @Test
    fun aCastChangeOnEcoDoesNotRestart() = runTest {
        settings = Settings(engine = EngineKind.ECO)
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val flushes = sink.flushes
        engine.castChanged()
        runCurrent()
        assertEquals(flushes, sink.flushes)
    }

    @Test
    fun replayingASpeakerSentenceComesFromTheRing() = runTest {
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        repeat(3) { sink.hearNext(); runCurrent() }
        host.synthesized.clear()
        engine.skip(-1)
        runCurrent()
        engine.skip(-1)
        runCurrent()
        assertTrue(host.synthesized.none { it.first == "quote" || it.first == "he said" })
    }

    // ---- Spec v3 A3: Persona (multi-voice) is a runtime fact; the book's choice in Room is never touched ----

    /** The book's cast as Room holds it: Persona, a character in voice 5 speaking "c0s1" (display 6..10). */
    private val roomCast = PlaybackCast(
        VoiceCastMode.MULTI_VOICE,
        skipCues = null,
        narratorVoice = null,
        ranges = mapOf(SegmentRef(0, 1) to listOf(VoicedRange(6, 10, 5, false))),
    )
    private var castReads = 0

    /** The real planner over [roomCast], with spec v3's single-voice global default. */
    private fun persona(): CastPlanner = CastPlanner(
        load = { _, _ -> castReads++; roomCast },
        stamp = { CastStamp(roomCast.mode.name, null, 1, 1L) },
        generation = { 0L },
        defaults = { CastDefaults(VoiceCastMode.SINGLE_VOICE, skipCues = false) },
        speech = SpeechPrep.STORED,
    )

    private val PlaybackEngine.narration: VoiceCastMode get() = runtimeState.value.effectiveNarrationMode

    @Test
    fun personaDropsToOneVoiceOnEcoAndComesBackOnQualityWithTheBooksChoiceKept() = runTest {
        val engine = engine(8, cast = persona())
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(VoiceCastMode.MULTI_VOICE, engine.narration)
        assertTrue(host.synthesized.any { it.second.voiceId == 5 })
        sink.hearNext()
        runCurrent()

        host.synthesized.clear()
        engine.switchEngine(EngineKind.ECO) // the user's choice: saved
        runCurrent()
        assertEquals(EngineKind.ECO, engine.runtimeState.value.effectiveEngine)
        assertEquals(VoiceCastMode.SINGLE_VOICE, engine.narration)
        assertTrue("c0s1. read whole in one voice", host.synthesized.any { it.first == "c0s1." })
        assertTrue(host.synthesized.none { it.second.voiceId == 5 })
        assertEquals(listOf(EngineKind.ECO), savedEngines)

        host.synthesized.clear()
        engine.switchEngine(EngineKind.QUALITY)
        runCurrent()
        assertEquals(VoiceCastMode.MULTI_VOICE, engine.narration)
        assertTrue(host.synthesized.any { it.second.voiceId == 5 }) // the character is voiced again
        assertEquals(VoiceCastMode.MULTI_VOICE, roomCast.mode) // nothing to write it back from: Room kept Persona
    }

    @Test
    fun autoEcoReadsInOneVoiceForNowAndStopThenPlayBringsPersonaBack() = runTest {
        val engine = engine(8, cast = persona())
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        governor!!.onSignals(ResourceGovernor.Signals(thermal = ResourceGovernor.Thermal.CRITICAL))
        advanceTimeBy(ResourceGovernor.THERMAL_DWELL_MS + SynthesisPipeline.WATERMARK_POLL_MS)
        governor!!.evaluate()
        runCurrent()
        sink.hearNext() // Auto-Eco where s1 starts
        runCurrent()
        val r = engine.runtimeState.value
        assertEquals(EngineKind.ECO, r.effectiveEngine)
        assertEquals(VoiceCastMode.SINGLE_VOICE, r.effectiveNarrationMode)
        assertEquals(DowngradeReason.THERMAL, r.downgradeReason)
        assertTrue(savedEngines.isEmpty())

        governor!!.onSignals(ResourceGovernor.Signals())
        engine.stop()
        runCurrent()
        host.synthesized.clear()
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.runtimeState.value.effectiveEngine)
        assertEquals(VoiceCastMode.MULTI_VOICE, engine.narration)
        assertTrue(host.synthesized.any { it.second.voiceId == 5 })
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun aBookOnTheSingleVoiceDefaultIsReportedAsOneVoice() = runTest {
        val inherit = roomCast.copy(mode = VoiceCastMode.INHERIT)
        val planner = CastPlanner(
            load = { _, _ -> inherit },
            stamp = { null },
            generation = { 0L },
            defaults = { CastDefaults(VoiceCastMode.SINGLE_VOICE, skipCues = false) },
            speech = SpeechPrep.STORED,
        )
        val engine = engine(4, cast = planner)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(VoiceCastMode.SINGLE_VOICE, engine.narration)
        assertTrue(host.synthesized.none { it.second.voiceId == 5 })
    }
}
