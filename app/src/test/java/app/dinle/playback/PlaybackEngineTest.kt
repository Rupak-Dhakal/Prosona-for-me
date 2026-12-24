package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.PositionSource
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.prosody.SegmentContext
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.data.GovernorMode
import app.dinle.data.InstalledModel
import app.dinle.data.Settings
import app.dinle.importer.ModelManifest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackEngineTest {
    private val host = FakeHost()
    private val sink = FakeSink()
    private val positions = FakePositions()
    private val savedEngines = mutableListOf<EngineKind>()

    private var settings = Settings(engine = EngineKind.QUALITY)
    private var governor: ResourceGovernor? = null
    private var models = FakeBook.models
    private var language = BookLanguage.EN

    private fun TestScope.engine(vararg segmentCounts: Int): PlaybackEngine {
        val (book, chapters) = FakeBook.book(*segmentCounts, language = language)
        val clock = { testScheduler.currentTime }
        host.clock = clock
        return PlaybackEngine(
            scope = backgroundScope,
            host = host,
            sink = sink,
            findBook = { if (it == book.id) book else null },
            chapterText = { _, i -> chapters(i) },
            settings = { settings },
            installedModels = { models },
            positions = positions,
            saveEngineChoice = { savedEngines += it },
            clock = clock,
            governor = governor ?: ResourceGovernor(clock).also { governor = it },
        )
    }

    private val PlaybackEngine.status get() = state.value.status

    @Test
    fun playReportsPreparingWhileTheEngineLoadsThenPlayingWhenAudible() = runTest {
        val engine = engine(4)
        host.acquireGate = CompletableDeferred()
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        // Media3 maps PREPARING to STATE_BUFFERING + playWhenReady: the foreground service starts during the load.
        assertEquals(PlaybackStatus.PREPARING, engine.status)
        assertTrue(sink.queue.isEmpty())

        host.acquireGate!!.complete(Unit)
        runCurrent()
        assertEquals(PlaybackStatus.PREPARING, engine.status) // chunks queued, nothing heard yet
        assertTrue(sink.playing)
        assertEquals(44_100, sink.sampleRate)
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)

        assertEquals(SegmentRef(0, 0), sink.hearNext().ref)
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        assertEquals(SegmentRef(0, 0), engine.state.value.current)
        assertEquals(PositionSource.TTS, positions.saved.last().source)
    }

    @Test
    fun staleEpochChunksAndEventsAreDropped() = runTest {
        val engine = engine(4)
        host.blockFrom = 0
        host.honorCancel = false // the late result of the old run still comes back
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val oldEpoch = sink.acceptedEpoch

        engine.skip(+1)
        runCurrent()
        host.gate.complete(Unit)
        advanceTimeBy(50)
        runCurrent()

        assertTrue("no chunk of the superseded run reached the sink", sink.offered.none { it.epoch == oldEpoch })
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)

        val savedBefore = positions.saved.size
        sink.fireStaleAudible(oldEpoch, SegmentRef(0, 3))
        runCurrent()
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        assertEquals(savedBefore, positions.saved.size)
    }

    @Test
    fun skipDuringSynthesisDropsThatGenerationAndRestartsAtTheTarget() = runTest {
        val engine = engine(6)
        host.blockFrom = 1 // segment 0 synthesizes, segment 1 hangs in "native" code
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        val flushesBefore = sink.flushes

        engine.skip(+2)
        advanceTimeBy(20)
        runCurrent()
        assertEquals(0, host.cancelledCalls) // the native call cannot be interrupted
        assertEquals(flushesBefore + 1, sink.flushes)
        assertEquals(SegmentRef(0, 2), engine.state.value.current)
        assertEquals(PlaybackStatus.BUFFERING, engine.status)

        host.gate.complete(Unit)
        advanceTimeBy(20)
        runCurrent()
        assertEquals(1, host.cancelledCalls) // its audio is thrown away once it is done
        assertEquals(SegmentRef(0, 2), sink.hearNext().ref)
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
    }

    @Test
    fun aSkipSilencesTheOldSentenceAtOnceAndTheNextOneWaitsForTheRunningCall() = runTest {
        val engine = engine(6)
        host.blockFrom = 2 // segments 0 and 1 are ready, segment 2 is in "native" code when the reader taps
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        assertTrue(sink.playing)
        val offeredBefore = sink.offered.size

        engine.skip(+1)
        runCurrent() // no time passes: segment 2 is still being synthesized
        assertFalse("the old sentence is silent at once", sink.playing)
        assertTrue("nothing of the old run is left to hear", sink.queue.isEmpty())
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        assertEquals(PlaybackStatus.BUFFERING, engine.status)

        // The restart still joins the old producer: segment 1 is in the ring, but no new run starts beside the call.
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(offeredBefore, sink.offered.size)
        assertEquals(0, host.cancelledCalls)

        host.gate.complete(Unit)
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        assertTrue(sink.playing)
        assertTrue("only the new run is heard", sink.offered.drop(offeredBefore).all { it.epoch == sink.acceptedEpoch })
        assertEquals(SegmentRef(0, 1), sink.hearNext().ref)
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
    }

    @Test
    fun skipBackAtTheStartRestartsTheFirstSegment() = runTest {
        val engine = engine(3)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        engine.skip(-1)
        runCurrent()
        assertEquals(SegmentRef(0, 0), sink.queue.first().ref)
    }

    @Test
    fun switchEngineRestartsTheSameSegmentOnTheNewEngine() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext()
        runCurrent()
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        val flushesBefore = sink.flushes

        engine.switchEngine(EngineKind.ECO)
        runCurrent()

        assertEquals(EngineKind.ECO, host.acquired.last().kind)
        assertEquals(flushesBefore + 1, sink.flushes)
        assertEquals(22_050, sink.sampleRate)
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertEquals(PlaybackStatus.PREPARING, engine.status)
        sink.hearNext()
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(EngineKind.ECO, savedEngines.last())
    }

    @Test
    fun failedSwitchFallsBackToThePreviousEngineAndKeepsThePosition() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 3))
        runCurrent()
        sink.hearNext()
        runCurrent()
        host.failingKinds += EngineKind.ECO

        engine.switchEngine(EngineKind.ECO)
        runCurrent()

        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(PlaybackError.MODEL_LOAD_FAILED, engine.state.value.error)
        assertEquals(SegmentRef(0, 3), sink.queue.first().ref)
        assertEquals(44_100, sink.sampleRate)
    }

    @Test
    fun switchFailingTwiceGoesToErrorAndKeepsThePosition() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 2))
        runCurrent()
        sink.hearNext()
        runCurrent()
        host.failingKinds += setOf(EngineKind.ECO, EngineKind.QUALITY)

        engine.switchEngine(EngineKind.ECO)
        runCurrent()

        assertEquals(PlaybackStatus.ERROR, engine.status)
        assertEquals(PlaybackError.MODEL_LOAD_FAILED, engine.state.value.error)
        assertEquals(SegmentRef(0, 2), engine.state.value.current)
    }

    @Test
    fun playbackCrossesChapterBoundariesSkippingEmptyChaptersThenEnds() = runTest {
        val engine = engine(2, 0, 2)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val heard = List(4) { sink.hearNext().ref.also { runCurrent() } }
        assertEquals(listOf(SegmentRef(0, 0), SegmentRef(0, 1), SegmentRef(2, 0), SegmentRef(2, 1)), heard)
        assertEquals(SegmentRef(2, 1), engine.state.value.current)
        assertEquals(2, positions.saved.last().chapterIndex)

        sink.drain()
        runCurrent()
        assertEquals(PlaybackStatus.ENDED, engine.status)
        assertTrue(positions.flushes > 0)
    }

    @Test
    fun underrunGoesToBufferingNotPaused() = runTest {
        val engine = engine(4)
        host.blockFrom = 1
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        sink.drain() // the queue ran dry while segment 1 is still synthesizing
        runCurrent()
        assertEquals(PlaybackStatus.BUFFERING, engine.status)
        assertTrue(sink.playing)

        host.gate.complete(Unit)
        advanceTimeBy(20)
        runCurrent()
        sink.hearNext()
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
    }

    @Test
    fun pauseFlushesThePositionAndResumeContinues() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()

        engine.pause()
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertFalse(sink.playing)
        assertEquals(1, positions.flushes)
        assertEquals(SegmentRef(0, 0), engine.state.value.current) // the reader's dim underline sits here

        engine.resume()
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        assertTrue(sink.playing)
    }

    @Test
    fun skipWhilePausedStaysPaused() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        engine.pause()
        runCurrent()
        engine.skip(+1)
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertFalse(sink.playing)
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
    }

    @Test
    fun setSpeedRestartsTheCurrentSegmentAtTheNewSpeed() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext()
        runCurrent()
        host.synthesized.clear()

        engine.setSpeed(1.5f)
        runCurrent()
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertEquals("c0s1.", host.synthesized.first().first)
        assertEquals(1.35f, host.synthesized.first().second.speed, 1e-6f) // 1.5x × CALM's 0.90 (spec v3)
    }

    @Test
    fun producerBurstsToTheHighWatermarkThenIdlesUntilTheLowOne() = runTest {
        host.audioMs = 25_000 // QUALITY: high 60 s, low 20 s
        val engine = engine(10)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(3, host.synthesized.size) // 75 s buffered ≥ 60 s: stop

        sink.hearNext() // 50 s left: above low, still idle
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(3, host.synthesized.size)

        sink.hearNext() // 25 s
        sink.hearNext() // 0 s: below low, burst again
        advanceTimeBy(SynthesisPipeline.WATERMARK_POLL_MS + 1)
        runCurrent()
        assertEquals(6, host.synthesized.size)
    }

    @Test
    fun stopGoesIdleAndKeepsTheLastSpokenSegment() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 1))
        runCurrent()
        sink.hearNext()
        engine.stop()
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        assertTrue(sink.queue.isEmpty())
    }

    @Test
    fun noInstalledModelIsAnError() = runTest {
        val (book, chapters) = FakeBook.book(2)
        val engine = PlaybackEngine(
            backgroundScope, host, sink, { book }, { _, i -> chapters(i) }, { Settings() }, { emptyList() },
            positions, {},
        )
        engine.play(book.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(PlaybackStatus.ERROR, engine.state.value.status)
        assertEquals(PlaybackError.NO_MODEL, engine.state.value.error)
        assertNull(sink.queue.firstOrNull())
    }

    // ---- Phase 5 ----

    // ---- Voice (speaker) selection ----

    @Test
    fun thePersistedSpeakerForTheBooksLanguageReachesSynthesis() = runTest {
        settings = settings.copy(qualityVoiceIds = mapOf(BookLanguage.EN to 7, BookLanguage.TR to 2))
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(host.synthesized.isNotEmpty())
        assertTrue("EN book uses the EN speaker", host.synthesized.all { it.second.voiceId == 7 })
    }

    @Test
    fun theEcoSpeakerIsKeptApartFromTheQualityOne() = runTest {
        settings = Settings(engine = EngineKind.ECO, qualityVoiceIds = mapOf(BookLanguage.EN to 7), ecoVoiceIds = mapOf(BookLanguage.EN to 3))
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(host.synthesized.all { it.second.voiceId == 3 })
    }

    @Test
    fun aVoiceChangeWhilePlayingRestartsTheCurrentSentenceWithIt() = runTest {
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext()
        runCurrent()
        assertEquals(0, host.synthesized.last().second.voiceId)
        host.synthesized.clear()

        settings = settings.copy(qualityVoiceIds = mapOf(BookLanguage.EN to 4))
        engine.voiceChanged()
        runCurrent()

        assertEquals(SegmentRef(0, 1), sink.queue.first().ref) // the sentence being heard, again
        assertEquals("c0s1.", host.synthesized.first().first) // not served from the ring at the old voice
        assertTrue(host.synthesized.all { it.second.voiceId == 4 })
    }

    @Test
    fun anUnchangedVoiceDoesNotRestart() = runTest {
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val flushes = sink.flushes
        engine.voiceChanged()
        runCurrent()
        assertEquals(flushes, sink.flushes)
    }

    @Test
    fun previousSentenceComesFromTheRingWithoutSynthesis() = runTest {
        val engine = engine(8)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        repeat(4) { sink.hearNext(); runCurrent() } // heard 0..3
        host.synthesized.clear()

        repeat(3) {
            engine.skip(-1)
            runCurrent()
        }
        assertEquals(SegmentRef(0, 0), sink.queue.first().ref)
        assertTrue("◀ ×3 re-synthesized ${host.synthesized}", host.synthesized.none { it.first in setOf("c0s0.", "c0s1.", "c0s2.", "c0s3.") })
    }

    @Test
    fun resumeAfterALongPauseReplaysTheSentenceFromTheRing() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext()
        runCurrent()
        engine.pause()
        runCurrent()
        advanceTimeBy(PlaybackEngine.REPLAY_AFTER_PAUSE_MS + 1)
        host.synthesized.clear()

        engine.resume()
        runCurrent()
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertTrue(host.synthesized.none { it.first == "c0s1." })
        assertTrue(sink.playing)
    }

    @Test
    fun fiveMinutesPausedReleasesTheEngineAndPlayBuffersAgain() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        engine.pause()
        runCurrent()
        advanceTimeBy(PlaybackEngine.IDLE_RELEASE_MS - 1)
        runCurrent()
        assertEquals(0, host.releases)
        advanceTimeBy(2)
        runCurrent()
        assertEquals(1, host.releases)
        assertTrue(sink.queue.isEmpty())

        engine.resume()
        runCurrent()
        assertEquals(PlaybackStatus.BUFFERING, engine.status)
        assertEquals(SegmentRef(0, 0), sink.hearNext().ref)
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
    }

    @Test
    fun aReaderModeRoundTripPausesAndPlaysFromTheHeardSentenceWithoutAReloadOrARingFlush() = runTest {
        // Listen/Sync → Read sends pause(); Read → Sync/Listen and then Play sends play(from) at the sentence heard.
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // hearing s1
        runCurrent()
        val profiles = host.acquired.distinct()
        engine.pause()
        runCurrent()
        advanceTimeBy(60_000)
        host.synthesized.clear()

        engine.play(FakeBook.id, SegmentRef(0, 1))
        runCurrent()
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertTrue("s1 comes from the ring, not a new synthesis", host.synthesized.none { it.first == "c0s1." })
        assertEquals("the same model, never reloaded", profiles, host.acquired.distinct())
        assertEquals(0, host.releases)
    }

    @Test
    fun resumingBeforeTheIdleTimeoutKeepsTheEngine() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        engine.pause()
        runCurrent()
        advanceTimeBy(60_000)
        engine.resume()
        runCurrent()
        advanceTimeBy(PlaybackEngine.IDLE_RELEASE_MS)
        runCurrent()
        assertEquals(0, host.releases)
    }

    @Test
    fun stopIsSilentAtOnceWhileTheEngineIsStillBusy() = runTest {
        val engine = engine(6)
        host.blockFrom = 1 // segment 1 is in "native" code when the reader taps Stop
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(sink.playing)

        engine.stop()
        runCurrent() // no time passes
        assertFalse(sink.playing)
        assertTrue(sink.queue.isEmpty())
        assertEquals(0, host.cancelledCalls)

        val offered = sink.offered.size
        host.gate.complete(Unit)
        runCurrent()
        assertEquals(1, host.cancelledCalls) // joined, and its audio thrown away
        assertEquals(offered, sink.offered.size)
        assertEquals(PlaybackStatus.IDLE, engine.status)
    }

    @Test
    fun theSleepTimerIsSilentAtOnceWhileTheEngineIsStillBusy() = runTest {
        val engine = engine(6)
        host.blockFrom = 1
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        engine.setSleepTimer(SleepTimer.Minutes(1))
        runCurrent()

        advanceTimeBy(60_200)
        runCurrent()
        assertFalse(sink.playing)
        assertEquals(0, host.cancelledCalls)

        host.gate.complete(Unit)
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertTrue(sink.queue.isEmpty())
    }

    // --- Stop and the sleep timer show at once; the native call they cancel is still joined ------------------------

    /** Every status the UI is shown from now on, in order. */
    private fun TestScope.recordStatuses(engine: PlaybackEngine): List<PlaybackStatus> {
        val seen = mutableListOf<PlaybackStatus>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            engine.state.map { it.status }.distinctUntilChanged().collect { seen += it }
        }
        return seen
    }

    /** Playing segment 0 while segment 1 is in "native" code. */
    private fun TestScope.playingWithABusyEngine(): PlaybackEngine {
        val engine = engine(6)
        host.blockFrom = 1
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        return engine
    }

    @Test
    fun stopShowsIdleWhileTheNativeCallStillRunsAndNothingBouncesBack() = runTest {
        val engine = playingWithABusyEngine()
        val oldEpoch = sink.acceptedEpoch
        val seen = recordStatuses(engine)

        engine.stop()
        runCurrent() // no time passes: the call has not returned
        assertEquals(0, host.cancelledCalls)
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertEquals(0L, engine.state.value.bufferedMs)
        assertEquals("the place is on its way to disk before anyone acts on IDLE", 1, positions.flushes)

        // The old run's late callbacks: a sentence start, and then the call itself.
        val saved = positions.saved.size
        sink.fireStaleAudible(oldEpoch, SegmentRef(0, 1))
        runCurrent()
        host.gate.complete(Unit)
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        assertEquals(listOf(PlaybackStatus.PLAYING, PlaybackStatus.IDLE), seen)
        assertEquals(SegmentRef(0, 0), engine.state.value.current)
        assertEquals(saved, positions.saved.size)
    }

    @Test
    fun theSleepTimerShowsPausedWhileTheNativeCallStillRunsAndResumeStartsCleanly() = runTest {
        val engine = playingWithABusyEngine()
        engine.setSleepTimer(SleepTimer.Minutes(1))
        val seen = recordStatuses(engine)

        advanceTimeBy(60_200)
        runCurrent()
        assertEquals(0, host.cancelledCalls)
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertNull("the timer's pill goes with it", engine.sleepTimer.value)
        assertNull(engine.state.value.sleepAtMillis)

        engine.resume() // before the old call has returned: it waits for the join, then restarts the sentence
        runCurrent()
        assertEquals(0, host.cancelledCalls)
        host.gate.complete(Unit)
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        assertEquals(SegmentRef(0, 0), sink.hearNext().ref)
        runCurrent()
        assertEquals(
            listOf(PlaybackStatus.PLAYING, PlaybackStatus.PAUSED, PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING),
            seen,
        )
    }

    @Test
    fun rapidStopsStayIdle() = runTest {
        val engine = playingWithABusyEngine()
        val seen = recordStatuses(engine)
        repeat(3) { engine.stop() }
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        engine.stop() // and one more while the first still joins
        runCurrent()
        host.gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(PlaybackStatus.PLAYING, PlaybackStatus.IDLE), seen)

        engine.play(FakeBook.id, SegmentRef(0, 2)) // no Stop is left over to swallow it
        runCurrent()
        assertEquals(SegmentRef(0, 2), sink.hearNext().ref)
        runCurrent()
        assertEquals(PlaybackStatus.PLAYING, engine.status)
    }

    @Test
    fun playRightAfterStopWaitsForTheOldCallAndThenPlays() = runTest {
        val engine = playingWithABusyEngine()
        val seen = recordStatuses(engine)
        val offered = sink.offered.size

        engine.stop()
        engine.play(FakeBook.id, SegmentRef(0, 3))
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertEquals("no new run beside the old call", offered, sink.offered.size)
        assertFalse(sink.playing)

        host.gate.complete(Unit)
        runCurrent()
        assertEquals(1, host.cancelledCalls)
        assertTrue(sink.offered.drop(offered).all { it.epoch == sink.acceptedEpoch })
        assertEquals(SegmentRef(0, 3), sink.hearNext().ref)
        runCurrent()
        assertEquals(
            listOf(PlaybackStatus.PLAYING, PlaybackStatus.IDLE, PlaybackStatus.PREPARING, PlaybackStatus.PLAYING),
            seen,
        )
    }

    @Test
    fun stopWhileTheModelLoadsShowsIdleAndStartsNoRun() = runTest {
        val engine = engine(4)
        host.acquireGate = CompletableDeferred()
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(PlaybackStatus.PREPARING, engine.status)
        val seen = recordStatuses(engine)

        engine.stop()
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        host.acquireGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf(PlaybackStatus.PREPARING, PlaybackStatus.IDLE), seen)
        assertTrue(host.synthStartedAt.isEmpty())
        assertFalse(sink.playing)
    }

    @Test
    fun aLoadThatFailsAfterStopShowsNoError() = runTest {
        val engine = engine(4)
        host.acquireGate = CompletableDeferred()
        host.failingKinds += EngineKind.QUALITY
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val seen = recordStatuses(engine)
        engine.stop()
        runCurrent()
        host.acquireGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf(PlaybackStatus.PREPARING, PlaybackStatus.IDLE), seen)
        assertNull(engine.state.value.error)
    }

    @Test
    fun stopDuringASkipsJoinShowsIdleAndTheCommandsBeforeItDoNotUndoIt() = runTest {
        val engine = playingWithABusyEngine()
        engine.skip(+1)
        runCurrent()
        assertEquals(PlaybackStatus.BUFFERING, engine.status)
        val seen = recordStatuses(engine)
        val calls = host.synthStartedAt.size

        engine.play(FakeBook.id, SegmentRef(0, 4)) // still in the inbox when Stop comes
        engine.stop()
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        host.gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(PlaybackStatus.BUFFERING, PlaybackStatus.IDLE), seen)
        assertEquals("no run starts only to be stopped", calls, host.synthStartedAt.size)
        assertFalse(sink.playing)
    }

    @Test
    fun endOfChapterSleepStopsAtTheChapterBoundary() = runTest {
        val engine = engine(2, 2)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        // A restart after setting it: the producer re-reads the timer and queues nothing past chapter 0.
        engine.setSleepTimer(SleepTimer.EndOfChapter)
        host.synthesized.clear()
        engine.skip(0)
        runCurrent()
        assertEquals(listOf(SegmentRef(0, 0), SegmentRef(0, 1)), sink.queue.map { it.ref })
        assertEquals(SleepTimer.EndOfChapter, engine.sleepTimer.value)

        sink.hearNext()
        sink.hearNext()
        runCurrent()
        sink.drain()
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
        assertNull(engine.sleepTimer.value)
        assertTrue(host.synthesized.none { it.first.startsWith("c1") })
    }

    @Test
    fun endOfChapterSleepSetLateStopsAtTheFirstFrameOfTheNextChapter() = runTest {
        val engine = engine(2, 2)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent() // all four segments are already queued
        sink.hearNext()
        engine.setSleepTimer(SleepTimer.EndOfChapter)
        runCurrent()
        sink.hearNext()
        sink.hearNext() // chapter 1 begins
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertEquals(SegmentRef(0, 1), engine.state.value.current)
    }

    @Test
    fun minutesSleepFadesOutThenPauses() = runTest {
        host.audioMs = 30_000
        val engine = engine(40)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        engine.setSleepTimer(SleepTimer.Minutes(1))
        runCurrent()
        assertEquals(testScheduler.currentTime + 60_000, engine.state.value.sleepAtMillis)

        advanceTimeBy(60_000 - SleepTimerJob.FADE_MS - 1)
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        assertTrue(sink.volumes.none { it < 1f })
        advanceTimeBy(SleepTimerJob.FADE_MS + 200)
        runCurrent()
        assertEquals(PlaybackStatus.PAUSED, engine.status)
        assertTrue(sink.volumes.any { it in 0.01f..0.99f })
        assertEquals(1f, sink.volumes.last()) // restored for the next play, after the pause
        assertNull(engine.state.value.sleepAtMillis)
    }

    // ---- Governor v2 (docs/specs/governor-quality-stable.md §4.1, E1–E9) ----

    private fun TestScope.thermal(t: ResourceGovernor.Thermal) {
        governor!!.onSignals(ResourceGovernor.Signals(thermal = t))
        runCurrent()
    }

    /** Past the thermal dwell; the producer's idle poll evaluates too, the explicit call covers a finished run. */
    private fun TestScope.passTheDwell() {
        advanceTimeBy(ResourceGovernor.THERMAL_DWELL_MS + SynthesisPipeline.WATERMARK_POLL_MS)
        governor!!.evaluate()
        runCurrent()
    }

    /** Hears the three 25 s segments of one burst: the buffer falls below low water and the next burst runs. */
    private fun TestScope.hearBurst() {
        repeat(3) { sink.hearNext(); runCurrent() }
        advanceTimeBy(SynthesisPipeline.WATERMARK_POLL_MS + 1)
        runCurrent()
    }

    private fun steps(text: String): Int = host.synthesized.first { it.first == text }.second.numSteps

    @Test
    fun adaptiveModerateLowersStepsAfterTheDwellWithoutAReload() = runTest { // E1
        host.audioMs = 25_000 // three segments reach the 60 s high watermark
        val engine = engine(12)
        governor!!.setMode(GovernorMode.ADAPTIVE)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertEquals(3, host.synthesized.size)
        val acquired = host.acquired.size

        thermal(ResourceGovernor.Thermal.MODERATE)
        passTheDwell()
        assertEquals(ResourceGovernor.Level.REDUCED, governor!!.level.value)
        hearBurst()

        assertEquals(6, host.synthesized.size)
        assertTrue(host.synthesized.take(3).all { it.second.numSteps == 5 })
        assertTrue(host.synthesized.drop(3).all { it.second.numSteps == ResourceGovernor.REDUCED_STEPS })
        assertEquals("no engine (re)load for a governor step", acquired, host.acquired.size)
        assertEquals(2, host.lastProfile!!.numThreads)
        assertTrue(host.acquired.all { it.numThreads == 2 })
    }

    @Test
    fun degradedFlipsWhenTheLoweredAudioIsHeard() = runTest { // E2
        host.audioMs = 25_000
        val engine = engine(12)
        governor!!.setMode(GovernorMode.ADAPTIVE)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        thermal(ResourceGovernor.Thermal.MODERATE)
        passTheDwell()
        repeat(3) {
            sink.hearNext()
            runCurrent()
            assertFalse("5-step audio is still playing", engine.state.value.degraded)
        }
        advanceTimeBy(SynthesisPipeline.WATERMARK_POLL_MS + 1)
        runCurrent()
        val lowered = host.synthesized.first { it.second.numSteps == ResourceGovernor.REDUCED_STEPS }.first
        assertFalse("synthesized, not yet heard", engine.state.value.degraded)

        val heard = sink.hearNext()
        runCurrent()
        assertEquals(lowered, "c${heard.ref.chapterIndex}s${heard.ref.segmentIndex}.")
        assertTrue(engine.state.value.degraded)
    }

    @Test
    fun aRestoreWaitsForABlockStart() = runTest { // E3
        host.audioMs = 25_000
        val engine = engine(12)
        governor!!.setMode(GovernorMode.ADAPTIVE)
        thermal(ResourceGovernor.Thermal.MODERATE)
        advanceTimeBy(ResourceGovernor.THERMAL_DWELL_MS)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(host.synthesized.all { it.second.numSteps == ResourceGovernor.REDUCED_STEPS }) // segments 0–2
        val acquired = host.acquired.size

        thermal(ResourceGovernor.Thermal.NONE)
        advanceTimeBy(ResourceGovernor.RECOVERY_MS)
        governor!!.evaluate()
        assertEquals(ResourceGovernor.Level.FULL, governor!!.level.value) // due before segment 3
        hearBurst()

        // FakeBook blocks are two segments: 3 ends block 1, so 4 is the first block start after the restore.
        assertEquals(ResourceGovernor.REDUCED_STEPS, steps("c0s3."))
        assertEquals(5, steps("c0s4."))
        assertEquals(5, steps("c0s5."))
        assertEquals(acquired, host.acquired.size)
    }

    @Test
    fun criticalSwitchesToEcoAtTheNextSentenceStartAndBackOnceCooled() = runTest { // E4, v1.7.1
        val engine = engine(8)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()

        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        assertEquals(ResourceGovernor.Level.ECO, governor!!.level.value)
        assertEquals(EngineKind.QUALITY, engine.state.value.engine) // never mid-sentence

        sink.hearNext() // segment 1 starts: the boundary
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.THERMAL)), events)
        assertTrue("an automatic switch is not the user's saved choice", savedEngines.isEmpty())

        thermal(ResourceGovernor.Thermal.NONE) // cooled down
        advanceTimeBy(ResourceGovernor.RECOVERY_MS)
        governor!!.evaluate()
        runCurrent()
        assertEquals(ResourceGovernor.Level.FULL, governor!!.level.value)
        assertEquals("never mid-sentence", EngineKind.ECO, engine.state.value.engine)
        val heard = sink.hearNext() // the next sentence start
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(heard.ref, sink.queue.first().ref) // the way back restarts the sentence just begun
        assertEquals(EngineKind.QUALITY, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertTrue("neither switch is the user's saved choice", savedEngines.isEmpty())
        assertEquals(1, events.size) // the way back is silent: the pill and notice just go away
    }

    @Test
    fun criticalWithoutAnEcoVoiceStaysOnThreeStepQuality() = runTest { // E5: nothing lighter to fall back to
        models = FakeBook.models.filter { it.kind == EngineKind.QUALITY }
        host.audioMs = 25_000
        val engine = engine(12)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val acquired = host.acquired.size
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        assertEquals(ResourceGovernor.Level.ECO, governor!!.level.value)
        hearBurst()

        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(host.synthesized.drop(3).all { it.second.numSteps == ResourceGovernor.MINIMAL_STEPS })
        assertEquals(acquired, host.acquired.size)
        sink.hearNext()
        runCurrent()
        assertTrue(engine.state.value.degraded)
    }

    /** v1.8.0: Supertonic 3 plus the lighter packs an existing user has (EN, TR), none of them for the book. */
    private fun useABookWithoutAnEcoVoice(bookLanguage: BookLanguage) {
        language = bookLanguage
        models = listOf(
            InstalledModel("q", EngineKind.QUALITY, "Q", "/q", ModelManifest.QUALITY_LANGUAGES, 1, 44_100, 10, "MIT", 1),
            InstalledModel("e-en", EngineKind.ECO, "E", "/e", setOf(BookLanguage.EN), 1, 22_050, 1, "MIT", 1),
            InstalledModel("e-tr", EngineKind.ECO, "T", "/t", setOf(BookLanguage.TR), 1, 22_050, 1, "MIT", 1),
        )
    }

    /** Heat with nothing lighter to fall back to: 3 steps on the resident engine, to the end of the book and back up. */
    private fun TestScope.heatWithoutAnEcoVoice(thermal: ResourceGovernor.Thermal) {
        host.audioMs = 25_000
        val events = mutableListOf<PlaybackEvent>()
        val engine = engine(15)
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val acquired = host.acquired.toList()
        assertEquals(listOf("q"), acquired.map { it.modelId }.distinct())

        thermal(thermal)
        passTheDwell()
        assertEquals(ResourceGovernor.Level.ECO, governor!!.level.value)
        val before = host.synthesized.size
        hearBurst()
        sink.hearNext()
        runCurrent()
        val hot = host.synthesized.drop(before)
        assertTrue("synthesis went on", hot.isNotEmpty())
        assertTrue("at the fewest steps", hot.all { it.second.numSteps == ResourceGovernor.MINIMAL_STEPS })
        assertTrue(hot.all { it.second.language == language })
        assertEquals(PlaybackStatus.PLAYING, engine.status)
        assertNull(engine.state.value.error)
        assertTrue("the chip says so", engine.state.value.degraded)
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)

        thermal(ResourceGovernor.Thermal.NONE)
        advanceTimeBy(ResourceGovernor.RECOVERY_MS)
        governor!!.evaluate()
        runCurrent()
        var guard = 0
        while (engine.state.value.current != SegmentRef(0, 14)) {
            check(guard++ < 40) { "stalled at ${engine.state.value.current} (${engine.status})" }
            if (sink.queue.isNotEmpty()) sink.hearNext()
            advanceTimeBy(SynthesisPipeline.WATERMARK_POLL_MS + 1)
            runCurrent()
        }
        assertEquals("back at full steps once cooled", 5, host.synthesized.last().second.numSteps)
        sink.drain()
        runCurrent()
        assertEquals(PlaybackStatus.ENDED, engine.status)
        assertEquals("no model was loaded for the heat or the way back", acquired, host.acquired)
        assertTrue("no lighter-voice notice for a switch that did not happen", events.isEmpty())
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun aSpanishBookWithoutAnEcoVoiceReadsOnThroughSevereHeat() = runTest {
        useABookWithoutAnEcoVoice(BookLanguage.ES)
        heatWithoutAnEcoVoice(ResourceGovernor.Thermal.SEVERE)
    }

    /** Croatian has no Piper voice at all: the main voice reads on, with no fallback loop, notice or reload. */
    @Test
    fun aCroatianBookReadsOnThroughSevereHeat() = runTest {
        useABookWithoutAnEcoVoice(BookLanguage.HR)
        heatWithoutAnEcoVoice(ResourceGovernor.Thermal.SEVERE)
    }

    @Test
    fun aCroatianBookReadsOnThroughCriticalHeat() = runTest {
        useABookWithoutAnEcoVoice(BookLanguage.HR)
        heatWithoutAnEcoVoice(ResourceGovernor.Thermal.CRITICAL)
    }

    @Test
    fun aGermanBookWithoutAnEcoVoiceReadsOnThroughCriticalHeat() = runTest {
        useABookWithoutAnEcoVoice(BookLanguage.DE)
        heatWithoutAnEcoVoice(ResourceGovernor.Thermal.CRITICAL)
    }

    @Test
    fun aStarvedProducerEscalatesToEcoWithTheRunwayCause() = runTest { // E6
        host.synthMs = 6_000 // six times slower than real time
        host.audioMs = 1_000
        val engine = engine(40)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(10 * host.synthMs + 1)
        runCurrent()

        assertEquals(ResourceGovernor.Level.ECO, governor!!.level.value)
        assertEquals(ResourceGovernor.Cause.RUNWAY, governor!!.cause())
        val quality = host.synthesized.map { it.second.numSteps }
        // Primed after 20 s of synthesis (4 segments), then three samples at each notch.
        assertEquals(listOf(5, 5, 5, 5, 4, 4, 4, 3, 3, 3), quality.take(10))
        assertTrue("no QUALITY reload on the way down", host.acquired.all { it.kind == EngineKind.QUALITY && it.numThreads == 2 })

        sink.hearNext() // Auto-Eco at the next audible sentence start
        advanceTimeBy(host.synthMs + 1) // the restart joins the producer, which is inside a 6 s "native" call
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.RUNWAY)), events)
    }

    private fun startGaps(): List<Long> = host.synthStartedAt.zipWithNext { a, b -> b - a }

    @Test
    fun pacingRestsOnlyWithAmpleRunway() = runTest { // E7
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        thermal(ResourceGovernor.Thermal.LIGHT)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(60_000)
        runCurrent()

        // Buffered after segment k is 4 (k + 1) s: below 30 s through segment 6, then a rest as long as the
        // synthesis until segment 14 reaches the 60 s high watermark, where the producer idles.
        assertEquals(15, host.synthStartedAt.size)
        assertEquals(List(7) { 1_000L } + List(7) { 2_000L }, startGaps())
    }

    @Test
    fun aCoolPhoneIsNeverPaced() = runTest { // E7, cool
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(15, host.synthStartedAt.size)
        assertTrue(startGaps().all { it == 1_000L })
    }

    @Test
    fun aSkipDuringAPacingRestRestartsAtOnce() = runTest { // E8
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        thermal(ResourceGovernor.Thermal.LIGHT)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(8_500) // segment 7 ended at 8 000 with 32 s buffered: resting until 9 000
        runCurrent()
        val startsBefore = host.synthStartedAt.size
        val skippedAt = testScheduler.currentTime

        engine.skip(+1)
        runCurrent()
        assertEquals(startsBefore + 1, host.synthStartedAt.size) // segments 1–7 come from the ring
        assertEquals(skippedAt, host.synthStartedAt.last())
    }

    @Test
    fun ecoIsNeverPaced() = runTest { // E9
        settings = Settings(engine = EngineKind.ECO)
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        thermal(ResourceGovernor.Thermal.LIGHT)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(host.synthStartedAt.size >= 5) // ECO high watermark 20 s
        assertTrue(startGaps().all { it == 1_000L })
    }

    @Test
    fun pauseThenIdleReleaseCancelsAPacingRest() = runTest {
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        thermal(ResourceGovernor.Thermal.LIGHT)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(8_500) // resting
        runCurrent()
        engine.pause()
        runCurrent()
        advanceTimeBy(PlaybackEngine.IDLE_RELEASE_MS + 1)
        runCurrent()
        assertEquals(1, host.releases) // the 5-minute idle unload still happens while pacing
        val starts = host.synthStartedAt.size
        advanceTimeBy(10 * 60_000)
        runCurrent()
        assertEquals("nothing runs after the halt", starts, host.synthStartedAt.size)
        assertTrue(sink.queue.isEmpty())
    }

    @Test
    fun stopCancelsAPacingRestAtOnce() = runTest {
        host.synthMs = 1_000
        host.audioMs = 4_000
        val engine = engine(40)
        thermal(ResourceGovernor.Thermal.LIGHT)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(8_500) // resting
        runCurrent()
        engine.stop()
        runCurrent()
        val starts = host.synthStartedAt.size
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(starts, host.synthStartedAt.size)
        assertEquals(PlaybackStatus.IDLE, engine.status)
    }

    // ---- Device fixes ----

    @Test
    fun sustainedSevereStepsDownToTheLighterVoiceWithoutSaving() = runTest { // v1.7.1: the automatic safety net
        val engine = engine(12)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        thermal(ResourceGovernor.Thermal.SEVERE)
        advanceTimeBy(ResourceGovernor.THERMAL_DWELL_MS - 1_000)
        governor!!.evaluate()
        runCurrent()
        assertEquals("a blip shorter than the dwell changes nothing", ResourceGovernor.Level.FULL, governor!!.level.value)
        passTheDwell()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertTrue("Quality was never lowered on the way", host.synthesized.all { it.second.numSteps == 5 })
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.THERMAL)), events)
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)
        assertTrue(savedEngines.isEmpty())
    }

    /** One recovery period, then the governor's new level reaches the actor before the next sentence is heard. */
    private fun TestScope.coolDown() {
        advanceTimeBy(ResourceGovernor.RECOVERY_MS)
        governor!!.evaluate()
        runCurrent()
    }

    @Test
    fun aWarmPhoneKeepsTheLighterVoiceUntilItIsCool() = runTest { // hysteresis: no flapping at MODERATE
        val engine = autoEcoAtSegmentOne()
        thermal(ResourceGovernor.Thermal.MODERATE)
        repeat(5) {
            coolDown()
            sink.hearNext()
            runCurrent()
            assertEquals(EngineKind.ECO, engine.state.value.engine)
        }
        thermal(ResourceGovernor.Thermal.LIGHT)
        coolDown()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun heatReturningSoonAfterTheWayBackStepsDownAgainAndWaitsLongerToReturn() = runTest {
        val engine = autoEcoAtSegmentOne(segmentCount = 30)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        thermal(ResourceGovernor.Thermal.NONE)
        coolDown()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)

        thermal(ResourceGovernor.Thermal.CRITICAL) // a relapse
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.THERMAL)), events)

        thermal(ResourceGovernor.Thermal.NONE)
        coolDown()
        sink.hearNext()
        runCurrent()
        assertEquals("the relapse doubled the cool-down", EngineKind.ECO, engine.state.value.engine)
        coolDown()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun theWayBackWaitsWhilePausedAndHappensAtTheFirstSentenceHeardAfterResume() = runTest {
        val engine = autoEcoAtSegmentOne()
        engine.pause()
        runCurrent()
        thermal(ResourceGovernor.Thermal.NONE)
        coolDown()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        engine.resume()
        runCurrent()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun theRetiredAutoEcoSwitchNoLongerTurnsTheSafetyNetOff() = runTest { // a v1.7.0 "off" in a test double
        settings = settings.copy(autoEco = false)
        val engine = autoEcoAtSegmentOne()
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun aBookWithOnlyALighterVoicePlaysOnItWithoutAnErrorOrAWrite() = runTest { // a v1.7.0 Power Saver-only install
        models = FakeBook.models.filter { it.kind == EngineKind.ECO }
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        assertTrue(engine.status != PlaybackStatus.ERROR)
        assertNull(engine.state.value.error)
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertTrue(savedEngines.isEmpty())

        // The main voice is installed later: the next session prefers it again.
        engine.stop()
        runCurrent()
        models = FakeBook.models
        engine.play(FakeBook.id, SegmentRef(0, 1))
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun manualQualityAfterAutoEcoStartsCleanAtFiveSteps() = runTest { // bug 1
        val engine = engine(12)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        sink.hearNext() // Auto-Eco at segment 1
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        thermal(ResourceGovernor.Thermal.NONE)
        val acquiredBefore = host.acquired.size
        host.synthesized.clear()

        engine.switchEngine(EngineKind.QUALITY)
        runCurrent()

        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(ResourceGovernor.Level.FULL, governor!!.level.value)
        assertFalse(engine.state.value.degraded)
        assertTrue(host.synthesized.isNotEmpty())
        assertTrue("5 steps from the first sentence", host.synthesized.all { it.second.numSteps == 5 })
        assertTrue(host.acquired.drop(acquiredBefore).all { it.kind == EngineKind.QUALITY && it.numThreads == 2 })
        repeat(3) { sink.hearNext(); runCurrent() }
        assertFalse(engine.state.value.degraded)
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(EngineKind.QUALITY, savedEngines.last())
        assertEquals(1, events.size) // no second Auto-Eco
    }

    @Test
    fun savingBatteryTurnedOnWhilePlayingUnpluggedBelow20Applies() = runTest { // bug 2
        host.audioMs = 25_000
        val engine = engine(12)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        governor!!.onSignals(ResourceGovernor.Signals(batteryPercent = 15, charging = false))
        runCurrent()
        assertEquals(ResourceGovernor.Level.FULL, governor!!.level.value) // default mode: nothing

        governor!!.setMode(GovernorMode.ADAPTIVE) // what AppContainer's Settings collector calls
        runCurrent()
        assertEquals(ResourceGovernor.Level.MINIMAL, governor!!.level.value)
        assertEquals(ResourceGovernor.Cause.POWER, governor!!.cause())
        hearBurst()
        assertTrue(host.synthesized.drop(3).all { it.second.numSteps == ResourceGovernor.MINIMAL_STEPS })
        sink.hearNext()
        runCurrent()
        assertTrue(engine.state.value.degraded)
    }

    // ---- Spec v3 A3: preferred vs effective, Stop after Auto-Eco, live prosody changes ----

    /** Plays, then Auto-Eco (CRITICAL past its dwell) switches to ECO where segment 1 starts. */
    private fun TestScope.autoEcoAtSegmentOne(segmentCount: Int = 12): PlaybackEngine {
        val engine = engine(segmentCount)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        return engine
    }

    @Test
    fun runtimeStateReportsWhatIsReallyPlayingAndThePreset() = runTest {
        settings = settings.copy(prosodyPreset = ProsodyPreset.NATURAL)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        val r = engine.runtimeState.value
        assertEquals(EngineKind.QUALITY, r.effectiveEngine)
        assertEquals(VoiceCastMode.SINGLE_VOICE, r.effectiveNarrationMode) // no cast: one voice
        assertEquals(ResourceGovernor.Level.FULL, r.governorLevel)
        assertFalse(r.degraded)
        assertEquals(DowngradeReason.NONE, r.downgradeReason)
        assertEquals(ProsodyPreset.NATURAL, r.prosodyPreset)
    }

    @Test
    fun autoEcoLeavesTheSavedEngineOnQualityAndReportsEcoAtRuntime() = runTest {
        val engine = autoEcoAtSegmentOne()
        assertTrue("Auto-Eco never writes the engine preference", savedEngines.isEmpty())
        val r = engine.runtimeState.value
        assertEquals(EngineKind.ECO, r.effectiveEngine)
        assertEquals(VoiceCastMode.SINGLE_VOICE, r.effectiveNarrationMode)
        assertEquals(ResourceGovernor.Level.ECO, r.governorLevel)
        assertEquals(DowngradeReason.THERMAL, r.downgradeReason)
    }

    @Test
    fun aDegradedQualityRunReportsItsCause() = runTest {
        models = FakeBook.models.filter { it.kind == EngineKind.QUALITY } // no lighter voice to step down to
        host.audioMs = 25_000
        val engine = engine(12)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        hearBurst()
        sink.hearNext()
        runCurrent()
        val r = engine.runtimeState.value
        assertEquals(EngineKind.QUALITY, r.effectiveEngine)
        assertTrue(r.degraded)
        assertEquals(DowngradeReason.THERMAL, r.downgradeReason)
    }

    @Test
    fun stopAfterAutoEcoReturnsToTheSavedEngineWithoutWritingIt() = runTest {
        val engine = autoEcoAtSegmentOne()
        engine.stop()
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(EngineKind.QUALITY, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        // The switch back happens while nothing is engaged: that path must honour save = false too.
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun playAfterStopStartsOnQualityAtFullStepsOnceThePhoneHasCooled() = runTest {
        val engine = autoEcoAtSegmentOne()
        engine.stop()
        runCurrent()
        thermal(ResourceGovernor.Thermal.NONE)
        host.synthesized.clear()
        val acquiredBefore = host.acquired.size

        engine.play(FakeBook.id, SegmentRef(0, 1))
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertEquals(44_100, sink.sampleRate)
        assertTrue(host.acquired.drop(acquiredBefore).all { it.kind == EngineKind.QUALITY })
        assertTrue("the new session starts clean", host.synthesized.all { it.second.numSteps == 5 })
        assertEquals(ResourceGovernor.Level.FULL, governor!!.level.value)
        sink.hearNext()
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun playAfterStopWhileStillCriticalStaysOnEcoUntilACooledSession() = runTest {
        val engine = autoEcoAtSegmentOne()
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.stop()
        runCurrent()

        engine.play(FakeBook.id, SegmentRef(0, 1)) // the phone is still CRITICAL
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(22_050, sink.sampleRate)
        assertEquals(EngineKind.ECO, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.THERMAL)), events)

        engine.stop()
        runCurrent()
        thermal(ResourceGovernor.Thermal.NONE)
        engine.play(FakeBook.id, SegmentRef(0, 1))
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun aRunwayAutoEcoEndsWithItsSession() = runTest { // a runway ECO never recovers on its own
        host.synthMs = 6_000
        host.audioMs = 1_000
        val engine = engine(40)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(10 * host.synthMs + 1)
        runCurrent()
        sink.hearNext()
        advanceTimeBy(host.synthMs + 1)
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(DowngradeReason.RUNWAY, engine.runtimeState.value.downgradeReason)

        engine.stop()
        advanceTimeBy(host.synthMs + 1) // Stop joins the ECO producer, which is inside a 6 s "native" call
        runCurrent()
        host.synthMs = 0
        host.synthesized.clear()
        engine.play(FakeBook.id, SegmentRef(0, 2))
        runCurrent()
        assertEquals(EngineKind.QUALITY, engine.state.value.engine)
        assertTrue(host.synthesized.isNotEmpty())
        assertTrue(host.synthesized.all { it.second.numSteps == 5 })
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun theUsersOwnSwitchWhileStoppedIsSaved() = runTest {
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        engine.stop()
        runCurrent()
        engine.switchEngine(EngineKind.ECO)
        runCurrent()
        assertEquals(listOf(EngineKind.ECO), savedEngines)
        assertEquals(EngineKind.ECO, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason) // the user's choice
    }

    @Test
    fun stopWithoutAutoEcoKeepsTheEngineAndSavesNothing() = runTest {
        settings = Settings(engine = EngineKind.ECO)
        val engine = engine(4)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        engine.stop()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertTrue(savedEngines.isEmpty())
    }

    @Test
    fun aPresetChangeRestartsTheCurrentSentenceAtTheNewTempoWithoutAReload() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext() // hearing s1, made at CALM's 0.90x
        runCurrent()
        val profiles = host.acquired.distinct()
        host.synthesized.clear()

        engine.setProsody(ProsodyPreset.BRISK, pauseScale = 1f)
        runCurrent()
        assertEquals(SegmentRef(0, 1), sink.queue.first().ref)
        assertEquals("not the CALM buffer from the ring", "c0s1.", host.synthesized.first().first)
        host.synthesized.forEach { assertEquals(1.05f, it.second.speed, 1e-6f) }
        assertEquals("the same model, never reloaded", profiles, host.acquired.distinct())
        assertEquals(0, host.releases)
        assertEquals(ProsodyPreset.BRISK, engine.runtimeState.value.prosodyPreset)
    }

    @Test
    fun aPauseScaleChangeIsHeardFromTheCurrentSentenceAndReusesItsSpeech() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        sink.hearNext()
        runCurrent()
        host.synthesized.clear()

        engine.setProsody(ProsodyPreset.CALM, pauseScale = 2.0f)
        runCurrent()
        val chunk = sink.queue.first()
        assertEquals(SegmentRef(0, 1), chunk.ref)
        assertTrue("same tempo: s1's speech comes from the ring", host.synthesized.none { it.first == "c0s1." })
        val chapter = FakeBook.book(6).second(0)
        val planned = ProsodyPlanner.plan(SegmentContext.of(chapter, 1), BookLanguage.EN, ProsodyPreset.CALM, 1f, 2.0f)
        assertEquals(planned.trailingPauseMs, chunk.gapMs)
    }

    @Test
    fun anUnchangedProsodyDoesNotRestart() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        val flushes = sink.flushes
        engine.setProsody(ProsodyPreset.CALM, pauseScale = 1f)
        runCurrent()
        assertEquals(flushes, sink.flushes)
    }

    @Test
    fun aProsodyChangeWhileStoppedOnlyUpdatesTheRuntimeState() = runTest {
        val engine = engine(6)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        engine.stop()
        runCurrent()
        val flushes = sink.flushes
        engine.setProsody(ProsodyPreset.BRISK, pauseScale = 1f)
        runCurrent()
        assertEquals(flushes, sink.flushes)
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertEquals(ProsodyPreset.BRISK, engine.runtimeState.value.prosodyPreset)
    }

    // ---- A3.1 P0-1: the user's own Eco during an Auto-Eco session is a choice, not a no-op ----

    /** A starved producer escalates to ECO (cause RUNWAY), applied where segment 1 starts. */
    private fun TestScope.runwayAutoEco(): PlaybackEngine {
        host.synthMs = 6_000
        host.audioMs = 1_000
        val engine = engine(40)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        advanceTimeBy(10 * host.synthMs + 1)
        runCurrent()
        sink.hearNext()
        advanceTimeBy(host.synthMs + 1) // the restart joins the producer, which is inside a 6 s "native" call
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(DowngradeReason.RUNWAY, engine.runtimeState.value.downgradeReason)
        return engine
    }

    @Test
    fun choosingEcoDuringAThermalAutoEcoSavesItAndEndsTheDowngrade() = runTest {
        val engine = autoEcoAtSegmentOne()
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        val flushes = sink.flushes
        val acquired = host.acquired.size

        engine.switchEngine(EngineKind.ECO) // already on ECO, but now because the user says so
        runCurrent()
        assertEquals(listOf(EngineKind.ECO), savedEngines)
        assertEquals(EngineKind.ECO, engine.runtimeState.value.effectiveEngine)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertEquals("nothing to restart", flushes, sink.flushes)
        assertEquals(acquired, host.acquired.size)

        // The fake store does not feed the choice back into settings (still QUALITY): ECO must hold on its own.
        engine.stop()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        engine.play(FakeBook.id, SegmentRef(0, 2)) // the phone is still CRITICAL: no new Auto-Eco either
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(22_050, sink.sampleRate)
        sink.hearNext()
        runCurrent()
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertEquals(listOf(EngineKind.ECO), savedEngines)
        assertTrue(events.isEmpty())
    }

    @Test
    fun choosingEcoDuringARunwayAutoEcoSavesItAndEndsTheDowngrade() = runTest {
        val engine = runwayAutoEco()
        engine.switchEngine(EngineKind.ECO)
        runCurrent()
        assertEquals(listOf(EngineKind.ECO), savedEngines)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)

        engine.stop()
        advanceTimeBy(host.synthMs + 1) // Stop joins the ECO producer, which is inside a 6 s "native" call
        runCurrent()
        host.synthMs = 0
        engine.play(FakeBook.id, SegmentRef(0, 2)) // a runway episode never blocks Quality: only the choice keeps ECO
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(listOf(EngineKind.ECO), savedEngines)
    }

    @Test
    fun aSameEngineSwitchWithoutSaveRestartsNothingAndWritesNothing() = runTest {
        val engine = engine(12)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell() // arms Auto-Eco for the next sentence start
        engine.switchEngine(EngineKind.ECO) // the user gets there first
        runCurrent()
        assertEquals(listOf(EngineKind.ECO), savedEngines)
        val flushes = sink.flushes
        val acquired = host.acquired.size

        sink.hearNext() // the armed Auto-Eco switches to ECO with save = false: the engine already is ECO
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals("no second write", listOf(EngineKind.ECO), savedEngines)
        assertEquals(flushes, sink.flushes)
        assertEquals(acquired, host.acquired.size)
    }

    @Test
    fun choosingEcoWhileAutoEcoIsArmedDisarmsIt() = runTest { // A4: the user got there before the sentence start
        val engine = engine(12)
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        sink.hearNext()
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell() // Auto-Eco armed for the next sentence start, not yet applied
        engine.switchEngine(EngineKind.ECO)
        runCurrent()

        sink.hearNext() // the sentence start Auto-Eco was waiting for
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertTrue("no Auto-Eco notice for the user's own choice", events.isEmpty())
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
        assertEquals(listOf(EngineKind.ECO), savedEngines)

        // Not an Auto-Eco session, so Stop does not take the user's choice back.
        engine.stop()
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
    }

    // ---- A3.1 P1-3: the end of a session clears its degraded readout ----

    /** No lighter voice installed and CRITICAL: Quality drops to 3 steps, and the lowered audio is heard. */
    private fun TestScope.degradedQuality(segmentCount: Int = 12): PlaybackEngine {
        models = FakeBook.models.filter { it.kind == EngineKind.QUALITY }
        host.audioMs = 25_000
        val engine = engine(segmentCount)
        engine.play(FakeBook.id, SegmentRef(0, 0))
        runCurrent()
        thermal(ResourceGovernor.Thermal.CRITICAL)
        passTheDwell()
        hearBurst()
        sink.hearNext()
        runCurrent()
        assertTrue(engine.state.value.degraded)
        assertTrue(engine.runtimeState.value.degraded)
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)
        return engine
    }

    private fun assertNotDegraded(engine: PlaybackEngine) {
        assertFalse("state.degraded", engine.state.value.degraded)
        assertFalse("runtimeState.degraded", engine.runtimeState.value.degraded)
        assertEquals(DowngradeReason.NONE, engine.runtimeState.value.downgradeReason)
    }

    @Test
    fun stopClearsTheDegradedReadout() = runTest {
        val engine = degradedQuality()
        engine.stop()
        runCurrent()
        assertEquals(PlaybackStatus.IDLE, engine.status)
        assertNotDegraded(engine)
    }

    @Test
    fun theEndOfTheBookClearsTheDegradedReadout() = runTest {
        val engine = degradedQuality(segmentCount = 4) // the lowered segment heard is the book's last
        sink.drain()
        runCurrent()
        assertEquals(PlaybackStatus.ENDED, engine.status)
        assertNotDegraded(engine)
    }

    @Test
    fun aFailureClearsTheDegradedReadout() = runTest {
        val engine = degradedQuality()
        host.failingKinds += setOf(EngineKind.ECO, EngineKind.QUALITY)
        engine.switchEngine(EngineKind.ECO)
        runCurrent()
        assertEquals(PlaybackStatus.ERROR, engine.status)
        assertNotDegraded(engine)
    }

    @Test
    fun stopAfterAutoEcoClearsTheDegradedReadout() = runTest {
        val engine = autoEcoAtSegmentOne()
        engine.stop()
        runCurrent()
        assertNotDegraded(engine)
    }

    // ---- A3.1 P2-1: a new session's Auto-Eco names heat, whatever the governor's last episode was ----

    @Test
    fun heatAfterARunwaySessionStartsAutoEcoWithTheThermalCause() = runTest {
        val engine = runwayAutoEco()
        engine.stop()
        advanceTimeBy(host.synthMs + 1)
        runCurrent()
        host.synthMs = 0
        val events = mutableListOf<PlaybackEvent>()
        backgroundScope.launch { engine.events.collect { events += it } }

        thermal(ResourceGovernor.Thermal.CRITICAL) // the phone heats up while nothing plays
        advanceTimeBy(ResourceGovernor.THERMAL_DWELL_MS + 1)
        assertEquals("the governor still names the old episode", ResourceGovernor.Cause.RUNWAY, governor!!.cause())

        engine.play(FakeBook.id, SegmentRef(0, 2))
        runCurrent()
        assertEquals(EngineKind.ECO, engine.state.value.engine)
        assertEquals(listOf<PlaybackEvent>(PlaybackEvent.AutoEco(ResourceGovernor.Cause.THERMAL)), events)
        assertEquals(DowngradeReason.THERMAL, engine.runtimeState.value.downgradeReason)
        assertTrue(savedEngines.isEmpty())
    }
}
