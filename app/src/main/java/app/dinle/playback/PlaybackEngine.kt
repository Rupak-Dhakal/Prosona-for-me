package app.dinle.playback

import android.util.Log
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.ChapterText
import app.dinle.core.model.PositionSource
import app.dinle.core.model.ReadingPosition
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.PlaybackController
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackState
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.core.tts.SynthesisParams
import app.dinle.data.InstalledModel
import app.dinle.data.Settings
import app.dinle.tts.EngineLoadException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** One-off notices for the UI that are not part of [PlaybackState]. */
sealed interface PlaybackEvent {
    /**
     * §3.5 ECO level: the governor moved playback to the lighter voice for [cause]. v1.7.1: a THERMAL episode returns
     * to the preferred engine on its own once the phone has cooled; a RUNWAY one lasts its session.
     */
    data class AutoEco(val cause: ResourceGovernor.Cause) : PlaybackEvent
}

/**
 * The one [PlaybackController] (§3.3): a single actor that owns the producer, the sink and the state machine.
 * UI calls and MediaSession calls both become messages in one inbox, and sink/producer callbacks join the same
 * inbox, so every state change happens on the actor, in order.
 *
 * Every Play-from, Skip, SetSpeed and SwitchEngine goes through [restartAt]: epoch++ → flush the sink →
 * cancel and join the producer → (optionally reload the engine) → start the producer at the segment.
 *
 * Phase 5 adds the [governor] (flow steps between segments, Auto-Eco at a sentence boundary), the [PlayedRing]
 * (◀ and replay-on-resume from memory), the sleep timer, and releasing the engine after [idleReleaseMs] paused.
 */
class PlaybackEngine(
    private val scope: CoroutineScope,
    private val host: EngineHost,
    private val sink: AudioSink,
    private val findBook: suspend (BookId) -> Book?,
    private val chapterText: suspend (Book, Int) -> ChapterText,
    private val settings: suspend () -> Settings,
    private val installedModels: suspend () -> List<InstalledModel>,
    private val positions: PositionWriter,
    private val saveEngineChoice: suspend (EngineKind) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val governor: ResourceGovernor = ResourceGovernor(clock),
    private val idleReleaseMs: Long = IDLE_RELEASE_MS,
    /** v1.2 spec §2.2: the pre-synthesis text-prep seam, handed to the producer as is. */
    speechPrep: SpeechPrep = SpeechPrep.STORED,
    /** v1.5.0 spec §3.3: the multi-voice plan of each QUALITY sentence; none by default. */
    private val cast: CastVoicing = CastVoicing.NONE,
) : PlaybackController {

    private sealed interface Msg {
        data class Play(val bookId: BookId, val from: SegmentRef) : Msg
        data object Pause : Msg
        data object Resume : Msg
        data class Skip(val delta: Int) : Msg
        data class SwitchEngine(val kind: EngineKind) : Msg
        data class SetSpeed(val speed: Float) : Msg
        data class SetProsody(val preset: ProsodyPreset, val pauseScale: Float) : Msg
        data object VoiceChanged : Msg
        data object CastChanged : Msg
        data object Stop : Msg
        data class Audible(val epoch: Int, val ref: SegmentRef, val charStart: Int) : Msg
        data class Drained(val epoch: Int) : Msg
        data class SinkFailed(val epoch: Int, val error: Throwable) : Msg
        data class Producer(val event: ProducerEvent) : Msg
        data class SetSleep(val timer: SleepTimer?) : Msg
        data object SleepExpired : Msg
        data class IdleTimeout(val pausedAt: Long) : Msg
        data class Governor(val level: ResourceGovernor.Level) : Msg
    }

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 8)

    /** Auto-Eco notices for a snackbar. */
    val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

    private val _runtime = MutableStateFlow(EffectivePlaybackState())

    /**
     * Spec v3 A3: the engine, narration and prosody really in use, next to the preferences in Settings and Room
     * (PlaybackState is frozen). Published by the actor on start, on audible, on an engine or preset switch and on a
     * governor change; read-only, never persisted.
     */
    val runtimeState: StateFlow<EffectivePlaybackState> = _runtime.asStateFlow()

    private val _sleepTimer = MutableStateFlow<SleepTimer?>(null)

    /** The running sleep timer (PlaybackState only carries the end time of a Minutes timer). */
    val sleepTimer: StateFlow<SleepTimer?> = _sleepTimer.asStateFlow()

    private val inbox = Channel<Msg>(Channel.UNLIMITED)
    private val ring = PlayedRing()
    private val sleep = SleepTimerJob(scope, clock, sink::setVolume) { inbox.trySend(Msg.SleepExpired) }
    private val pipeline = SynthesisPipeline(host, sink, clock, governor, ring, sleep::stopsBefore, speechPrep, cast)

    // Read by the producer's isCancelled lambda on the tts-synth thread; everything below it is actor-confined.
    private val epoch = AtomicInteger(0)
    private var source: SegmentSource? = null
    private var producer: Job? = null
    private var producerFinished = false
    private var playWhenReady = false
    private var kind: EngineKind? = null
    private var profile: EngineProfile? = null
    private var params: SynthesisParams? = null
    private var sampleRate = 0
    private var pauseScale = 1f
    private var preset = ProsodyPreset.DEFAULT
    private var speed: Float? = null
    private var narration = VoiceCastMode.SINGLE_VOICE
    private var pausedAt = 0L
    private var idleJob: Job? = null

    /** No producer and nothing queued although the state is PAUSED (idle release, sleep end): resume restarts. */
    private var halted = false

    /**
     * Counted up by every [stop], on the caller's thread: more than [stopsHandled] means a Stop is still in the inbox,
     * behind a message that may be waiting for a native call. [showingStop] shows it without waiting for its turn.
     */
    private val stopsRequested = MutableStateFlow(0)
    private var stopsHandled = 0

    /** The UI already shows a Stop whose message is still in the inbox: until its turn, [publish] keeps IDLE. */
    private var stopShown = false
    private var sleepStop = false
    private var autoEcoPending = false

    /** One Auto-Eco per episode, so a manual switch back to Quality while the level is still ECO is respected. */
    private var autoEcoSpent = false
    private var autoEcoCause = ResourceGovernor.Cause.THERMAL
    private var lastLevel = ResourceGovernor.Level.FULL

    /**
     * Spec v3 A3: the engine is ECO because Auto-Eco moved it there, not because the user chose it. The preference
     * still says QUALITY (Auto-Eco never saves), and the downgrade lasts one session: see [endAutoEcoSession].
     */
    private var autoEcoActive = false

    /** Stop ended an Auto-Eco session: the next Play checks that the governor no longer blocks Quality. */
    private var restoreQuality = false

    /**
     * v1.7.1: the heat episode behind a THERMAL Auto-Eco is over (the governor's hysteresis and recovery period both
     * passed): back to the preferred engine where the next sentence starts. Never saved.
     */
    private var recoverPending = false

    /**
     * v1.7.1: [kind] is ECO only because the preferred engine has no voice for this book's language (an install with
     * only lighter voices, such as a v1.7.0 Power Saver user's). Re-resolved for every new session and book.
     */
    private var availabilityFallback = false

    /**
     * Pending `degraded` changes, each from the segment where the producer applied it. They are published when that
     * segment becomes audible, so the "Quality ↓" chip follows the ear, like the highlight (not synthesis time).
     */
    private val degradedMarks = ArrayDeque<Pair<SegmentRef, Boolean>>()

    /** Real-time factor of recent synthesis (smoothed); diagnostics only, the governor uses RunwayMonitor. */
    val meanRtf: Double get() = pipeline.meanRtf

    init {
        sink.setListener(object : AudioSink.Listener {
            override fun onAudible(epoch: Int, ref: SegmentRef, charStart: Int) {
                inbox.trySend(Msg.Audible(epoch, ref, charStart))
            }

            override fun onDrained(epoch: Int) {
                inbox.trySend(Msg.Drained(epoch))
            }

            override fun onError(epoch: Int, error: Throwable) {
                inbox.trySend(Msg.SinkFailed(epoch, error))
            }
        })
        scope.launch {
            try {
                for (msg in inbox) {
                    try {
                        handle(msg)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // The actor must survive anything one message does; the position is kept for a retry.
                        Log.e(TAG, "playback failed on $msg", e)
                        fail(PlaybackError.SYNTHESIS_FAILED)
                    }
                }
            } finally {
                // §3.5 wake-lock discipline: whatever ends the actor, no ACTIVE state (wake lock, service) survives it.
                if (_state.value.status in ACTIVE) {
                    sink.pause()
                    publish { it.copy(status = PlaybackStatus.IDLE, bufferedMs = 0) }
                }
            }
        }
        scope.launch { governor.level.collect { inbox.trySend(Msg.Governor(it)) } }
    }

    override fun play(bookId: BookId, from: SegmentRef) {
        inbox.trySend(Msg.Play(bookId, from))
    }

    override fun pause() {
        inbox.trySend(Msg.Pause)
    }

    override fun resume() {
        inbox.trySend(Msg.Resume)
    }

    override fun skip(deltaSegments: Int) {
        inbox.trySend(Msg.Skip(deltaSegments))
    }

    override fun switchEngine(kind: EngineKind) {
        inbox.trySend(Msg.SwitchEngine(kind))
    }

    override fun setSpeed(speed: Float) {
        inbox.trySend(Msg.SetSpeed(speed.coerceIn(0.5f, 2.0f)))
    }

    /**
     * Spec v3 §6: the prosody preset or the pause scale changed in Settings. Both are planned per segment, so if a book
     * is engaged the current sentence restarts with them (like [setSpeed]): no engine reload, and the ring, keyed by
     * the planned tempo, never replays audio made at another one. Not on [PlaybackController], which is locked.
     */
    fun setProsody(preset: ProsodyPreset, pauseScale: Float) {
        inbox.trySend(Msg.SetProsody(preset, pauseScale.coerceIn(0.5f, 2.0f)))
    }

    /**
     * The voice for an engine and language changed in Settings: re-read it and, if a book is engaged, restart at
     * the current sentence with it (through [restartAt], like a speed change). Not on [PlaybackController]: the
     * contract is locked, and only the in-app voice sheet needs it.
     */
    fun voiceChanged() {
        inbox.trySend(Msg.VoiceChanged)
    }

    /**
     * v1.5.0 spec §3.3: the voice cast of a book changed (mode, skip, a voice, a merge, a reset) or its global
     * defaults did. If a book is engaged, restart at the current sentence so the change is heard from there on, like
     * [voiceChanged]. A finished background analysis does not call this: it is heard from the next run on.
     */
    fun castChanged() {
        inbox.trySend(Msg.CastChanged)
    }

    override fun setSleepTimer(timer: SleepTimer?) {
        inbox.trySend(Msg.SetSleep(timer))
    }

    override fun stop() {
        stopsRequested.update { it + 1 }
        inbox.trySend(Msg.Stop)
    }

    private suspend fun handle(msg: Msg) {
        when (msg) {
            is Msg.Play -> onPlay(msg.bookId, msg.from)
            Msg.Pause -> onPause()
            Msg.Resume -> onResume()
            is Msg.Skip -> onSkip(msg.delta)
            is Msg.SwitchEngine -> onSwitchEngine(msg.kind)
            is Msg.SetSpeed -> onSetSpeed(msg.speed)
            is Msg.SetProsody -> onSetProsody(msg.preset, msg.pauseScale)
            Msg.VoiceChanged -> onVoiceChanged()
            Msg.CastChanged -> onCastChanged()
            Msg.Stop -> onStop()
            is Msg.Audible -> onAudible(msg)
            is Msg.Drained -> onDrained(msg.epoch)
            is Msg.SinkFailed -> if (msg.epoch == epoch.get()) {
                Log.e(TAG, "audio output failed", msg.error)
                fail(PlaybackError.AUDIO_OUTPUT_FAILED)
            }
            is Msg.Producer -> onProducer(msg.event)
            is Msg.SetSleep -> onSetSleep(msg.timer)
            Msg.SleepExpired -> onSleepExpired()
            is Msg.IdleTimeout -> onIdleTimeout(msg.pausedAt)
            is Msg.Governor -> onGovernor(msg.level)
        }
    }

    private suspend fun onPlay(bookId: BookId, from: SegmentRef) {
        val newSession = !engaged()
        cancelIdleRelease()
        playWhenReady = true
        // §3.3: BUFFERING + playWhenReady from the moment Play is pressed, engine load included, or Media3
        // will not start the foreground service and the cached-app freezer can stall synthesis.
        publish { it.copy(status = PlaybackStatus.PREPARING, bookId = bookId, current = from, error = null) }

        val book = source?.book?.takeIf { it.id == bookId } ?: findBook(bookId)
        if (book == null) {
            playWhenReady = false
            publish { it.copy(status = PlaybackStatus.IDLE) }
            return
        }
        if (source?.book?.id != bookId) {
            source = SegmentSource(book) { chapterText(book, it) }
            ring.clear()
            // Another book may have a main voice in its language: a fallback for the last one does not carry over.
            if (availabilityFallback) dropAvailabilityFallback()
        }
        val start = source?.normalize(from) ?: return finish()
        val wanted = if (newSession) sessionEngine() else kind ?: preferredEngine()
        // Always "acquire": free when resident, and it picks up voice/pause settings changed since the last play.
        restartAt(start, PlaybackStatus.PREPARING) { prepareEngine(wanted) == null }
    }

    /**
     * Spec v3 A3: the engine a new session starts on. After an Auto-Eco session (ended by Stop, or by the book's end
     * or an error) it is the saved engine again, at full quality, unless the governor still blocks Quality right now;
     * then Auto-Eco applies again from the first sentence. Nothing here is saved. Otherwise the engine in use stays.
     */
    private suspend fun sessionEngine(): EngineKind {
        if (autoEcoActive) {
            autoEcoActive = false
            restoreQuality = true
            kind = null
        }
        recoverPending = false
        if (availabilityFallback) dropAvailabilityFallback() // a voice may have been installed since
        val wanted = kind ?: preferredEngine()
        if (!restoreQuality) return wanted
        restoreQuality = false
        if (wanted != EngineKind.QUALITY) return wanted
        if (governor.blocksQuality() && autoEcoAllowed()) {
            // blocksQuality() asks about heat alone; cause() may still name the last session's runway episode.
            startAutoEco(ResourceGovernor.Cause.THERMAL)
            return EngineKind.ECO
        }
        userChoseQuality() // the episode is over: start clean at full steps, not at its leftover level
        return wanted
    }

    /** Spec v3 A3: Stop ends an Auto-Eco session; back to the saved engine, which is not written (it already is it). */
    private suspend fun endAutoEcoSession() {
        recoverPending = false
        if (!autoEcoActive) return
        autoEcoActive = false
        restoreQuality = true
        onSwitchEngine(preferredEngine(), save = false)
    }

    /**
     * v1.7.1: the engine a session prefers: the saved one (always QUALITY since the manual choice was retired) when it
     * has a voice for this book's language, else the other one if that has a voice. Nothing here is saved.
     */
    private suspend fun preferredEngine(): EngineKind {
        val s = settings()
        val saved = s.engine
        val book = source?.book ?: return saved
        val models = installedModels()
        if (ProfileResolver.profile(saved, book.language, s, models) != null) return saved
        val other = if (saved == EngineKind.QUALITY) EngineKind.ECO else EngineKind.QUALITY
        if (ProfileResolver.profile(other, book.language, s, models) == null) return saved // NO_MODEL, as before
        availabilityFallback = true
        return other
    }

    private fun dropAvailabilityFallback() {
        availabilityFallback = false
        kind = null
    }

    /** v1.7.1: the phone has cooled; the lighter voice hands back to the preferred engine at this sentence start. */
    private suspend fun recoverFromAutoEco(at: SegmentRef) {
        recoverPending = false
        val target = preferredEngine()
        if (target == EngineKind.ECO) return
        autoEcoActive = false
        onSwitchEngine(target, save = false)
        if (kind == target) {
            Log.i(GOVERNOR_TAG, "auto-eco ended: cooled at ${at.tag()}")
        } else {
            autoEcoActive = true // the main voice did not load: the lighter one keeps reading, still for heat
        }
        publishRuntime()
    }

    private fun startAutoEco(cause: ResourceGovernor.Cause) {
        autoEcoActive = true
        autoEcoSpent = true
        autoEcoCause = cause
        _events.tryEmit(PlaybackEvent.AutoEco(cause))
    }

    private suspend fun onPause() {
        if (_state.value.status !in ACTIVE) return
        playWhenReady = false
        sink.pause()
        publish { it.copy(status = PlaybackStatus.PAUSED) }
        markPaused()
        positions.flush()
    }

    private suspend fun onResume() {
        val s = _state.value
        when (s.status) {
            PlaybackStatus.PAUSED -> {
                cancelIdleRelease()
                playWhenReady = true
                val current = s.current
                if (current != null && (halted || clock() - pausedAt > REPLAY_AFTER_PAUSE_MS)) {
                    // Phase 5: after a longer pause, start the sentence again; the ring makes this instant.
                    restartAt(current, PlaybackStatus.BUFFERING)
                } else {
                    sink.play()
                    publish { it.copy(status = if (sink.bufferedMs > 0) PlaybackStatus.PLAYING else PlaybackStatus.BUFFERING) }
                }
            }
            PlaybackStatus.IDLE, PlaybackStatus.ERROR -> {
                val bookId = s.bookId ?: return
                onPlay(bookId, s.current ?: SegmentRef(0, 0))
            }
            else -> Unit
        }
    }

    private suspend fun onSkip(delta: Int) {
        val src = source ?: return
        val current = _state.value.current ?: return
        val target = src.offset(current, delta)
        if (engaged()) {
            restartAt(target, PlaybackStatus.BUFFERING)
        } else {
            publish { it.copy(current = target) }
        }
    }

    /** §3.4 hot-switch protocol; a failed load falls back to the previous engine, keeping the position either way. */
    private suspend fun onSwitchEngine(target: EngineKind, save: Boolean = true) {
        val previous = kind
        if (!engaged()) {
            if (save && target == EngineKind.QUALITY) userChoseQuality()
            if (save) endAutoEcoByUser()
            kind = target
            profile = null
            publish { it.copy(engine = target) }
            narration = resolveNarration()
            publishRuntime()
            // Only the user's own choice is a preference: Auto-Eco and Stop's way back pass save = false.
            if (save) saveEngineChoice(target)
            return
        }
        if (target == previous) {
            // Already on it (Auto-Eco got there first): nothing restarts, but the user's own choice still ends
            // Auto-Eco and is saved, so Stop does not take it back. Auto-Eco's own call (save = false) stays a no-op.
            if (save) {
                if (target == EngineKind.QUALITY) userChoseQuality()
                endAutoEcoByUser()
                publishRuntime()
                saveEngineChoice(target)
            }
            return
        }
        val ref = _state.value.current ?: return
        // Before the restart, so the new run's first evaluate() already reads FULL (5 steps).
        if (save && target == EngineKind.QUALITY) userChoseQuality()
        if (save) endAutoEcoByUser()
        restartAt(ref, PlaybackStatus.PREPARING) {
            val error = prepareEngine(target, reportFailure = false)
            when {
                error == null -> true
                previous != null && prepareEngine(previous, reportFailure = false) == null -> {
                    publish { it.copy(error = error) } // keeps playing on the previous engine; the UI says why
                    true
                }
                else -> {
                    fail(PlaybackError.MODEL_LOAD_FAILED)
                    false
                }
            }
        }
        if (save) kind?.let { saveEngineChoice(it) }
    }

    /**
     * The user picked an engine by hand: whatever Auto-Eco did is over, and nothing is restored behind their back. An
     * Auto-Eco armed for the next sentence start is dropped too: it would claim the user's own choice as its own.
     */
    private fun endAutoEcoByUser() {
        autoEcoActive = false
        autoEcoPending = false
        restoreQuality = false
    }

    private suspend fun onSetSpeed(value: Float) {
        speed = value
        params = params?.copy(speed = value)
        val current = _state.value.current
        if (engaged() && current != null) restartAt(current, PlaybackStatus.BUFFERING)
    }

    private suspend fun onSetProsody(value: ProsodyPreset, scale: Float) {
        if (value == preset && scale == pauseScale) return
        preset = value
        pauseScale = scale
        publishRuntime()
        val current = _state.value.current
        if (engaged() && current != null) restartAt(current, PlaybackStatus.BUFFERING)
    }

    private suspend fun onVoiceChanged() {
        val book = source?.book ?: return
        val k = kind ?: return
        val old = params ?: return
        val voice = ProfileResolver.params(k, book.language, settings(), speed ?: old.speed).voiceId
        if (voice == old.voiceId) return
        params = old.copy(voiceId = voice)
        val current = _state.value.current
        if (engaged() && current != null) restartAt(current, PlaybackStatus.BUFFERING)
    }

    private suspend fun onCastChanged() {
        (cast as? CastPlanner)?.invalidate()
        val current = _state.value.current
        if (engaged() && current != null && kind == EngineKind.QUALITY) {
            restartAt(current, PlaybackStatus.BUFFERING)
        } else if (!engaged()) {
            narration = resolveNarration()
            publishRuntime()
        }
    }

    private suspend fun onStop() {
        stopsHandled++
        stopShown = false
        cancelIdleRelease()
        playWhenReady = false
        halt { publish { it.copy(status = PlaybackStatus.IDLE, bufferedMs = 0, degraded = false) } }
        ring.clear()
        endAutoEcoSession() // after IDLE: nothing is engaged, so this switch restarts nothing
        publishRuntime()
    }

    private suspend fun onAudible(msg: Msg.Audible) {
        if (msg.epoch != epoch.get()) return // a segment of a superseded run
        val bookId = _state.value.bookId ?: return
        if (sleep.stopsBefore(msg.ref)) {
            // Audio of the next chapter was already buffered when the timer was set: stop at its first frame.
            return onSleepExpired()
        }
        ring.heard(msg.ref)
        var degraded: Boolean? = null
        while (degradedMarks.isNotEmpty() && degradedMarks.first().first.isAtOrBefore(msg.ref)) {
            degraded = degradedMarks.removeFirst().second
        }
        if (degraded != null) Log.i(GOVERNOR_TAG, "audible degraded=$degraded at ${msg.ref.tag()}")
        publish {
            it.copy(
                current = msg.ref,
                status = if (playWhenReady) PlaybackStatus.PLAYING else it.status,
                bufferedMs = sink.bufferedMs,
                degraded = degraded ?: it.degraded,
            )
        }
        positions.save(ReadingPosition(bookId, msg.ref.chapterIndex, msg.charStart, PositionSource.TTS, clock()))
        publishRuntime()
        if (autoEcoPending && playWhenReady) {
            // §3.5 ECO: switch where this sentence starts; the restart repeats at most one 40 ms poll of it.
            autoEcoPending = false
            autoEcoSpent = true
            onSwitchEngine(EngineKind.ECO, save = false)
            if (kind == EngineKind.ECO) {
                Log.i(GOVERNOR_TAG, "auto-eco cause=$autoEcoCause at ${msg.ref.tag()}")
                startAutoEco(autoEcoCause)
                publishRuntime()
            }
        } else if (recoverPending && playWhenReady) {
            // Like the step down, the way back starts where a sentence starts, never mid-word.
            recoverFromAutoEco(msg.ref)
        }
    }

    private suspend fun onDrained(drainedEpoch: Int) {
        if (drainedEpoch != epoch.get() || !playWhenReady) return
        when {
            sleepStop -> sleep.chapterEnded()
            producerFinished -> finish()
            else -> publish { it.copy(status = PlaybackStatus.BUFFERING, bufferedMs = 0) }
        }
    }

    private suspend fun onProducer(event: ProducerEvent) {
        if (event.epoch != epoch.get()) return
        when (event) {
            is ProducerEvent.Finished -> {
                producerFinished = true
                // The sink may have drained before the producer noticed the book had ended.
                if (_state.value.status == PlaybackStatus.BUFFERING && sink.bufferedMs == 0L) finish()
            }
            is ProducerEvent.Failed -> {
                Log.e(TAG, "synthesis failed", event.cause)
                fail(event.error)
            }
            is ProducerEvent.Applied -> {
                val k = kind
                val degraded = k?.let { ResourceGovernor.isDegraded(it, event.level) } ?: false
                val steps = params?.let { p -> k?.let { ResourceGovernor.paramsFor(it, p, event.level).numSteps } }
                Log.i(GOVERNOR_TAG, "applied ${event.level} steps=$steps from=${event.from.tag()}")
                // Published when event.from is heard (onAudible), not now: synthesis runs up to 60 s ahead.
                val last = degradedMarks.lastOrNull()?.second ?: _state.value.degraded
                if (degraded != last) degradedMarks.addLast(event.from to degraded)
            }
            is ProducerEvent.Pacing -> Log.i(GOVERNOR_TAG, "pace ${if (event.active) "on" else "off"} ${event.detail}")
            is ProducerEvent.SleepLimit -> {
                sleepStop = true
                if (_state.value.status == PlaybackStatus.BUFFERING && sink.bufferedMs == 0L) sleep.chapterEnded()
            }
        }
    }

    private fun onSetSleep(timer: SleepTimer?) {
        sleep.set(timer, _state.value.current)
        sleepStop = false
        _sleepTimer.value = timer
        publish { it.copy(sleepAtMillis = sleep.endsAtMillis) }
    }

    /** The timer ran out (after its fade) or its chapter has been heard: pause, and resume restarts cleanly. */
    private suspend fun onSleepExpired() {
        if (_state.value.status !in ACTIVE) return clearSleepTimer()
        playWhenReady = false
        halted = true
        // Stops the producer too: nothing more is synthesized after the listener fell asleep.
        halt {
            publish { it.copy(status = PlaybackStatus.PAUSED, bufferedMs = 0) }
            clearSleepTimer()
            markPaused()
        }
    }

    private fun clearSleepTimer() {
        sleep.cancel() // after the pause, so restoring the volume is not heard
        sleepStop = false
        _sleepTimer.value = null
        publish { it.copy(sleepAtMillis = null) }
    }

    /** §3.4 release trigger: five minutes paused frees the native model; resume reloads it (BUFFERING). */
    private suspend fun onIdleTimeout(at: Long) {
        if (_state.value.status != PlaybackStatus.PAUSED || at != pausedAt) return
        halt()
        halted = true
        host.release()
    }

    /**
     * ECO arms Auto-Eco for the next sentence start; without an Eco voice Quality stays at 3 steps. Leaving ECO after a
     * THERMAL Auto-Eco arms the way back (v1.7.1). A RUNWAY Auto-Eco never leaves ECO while it reads: only Quality
     * samples can show the buffer refilled, so that episode ends with its session (Stop, the end, an error).
     */
    private suspend fun onGovernor(level: ResourceGovernor.Level) {
        if (level != lastLevel) {
            Log.i(GOVERNOR_TAG, "level $lastLevel->$level cause=${governor.cause()} ${governor.describe()}")
            lastLevel = level
            publishRuntime()
        }
        if (level != ResourceGovernor.Level.ECO) {
            autoEcoSpent = false
            autoEcoPending = false
            if (autoEcoActive && autoEcoCause == ResourceGovernor.Cause.THERMAL && kind == EngineKind.ECO) recoverPending = true
            return
        }
        recoverPending = false // heat came back before the sentence start
        if (kind == EngineKind.QUALITY && !autoEcoSpent && autoEcoAllowed()) {
            autoEcoCause = governor.cause() ?: ResourceGovernor.Cause.THERMAL
            autoEcoPending = true
        }
    }

    /**
     * The user picked Quality by hand (save = true; Auto-Eco passes false): it starts clean at full quality instead of
     * inheriting the episode that sent playback to Eco. The flush in restartAt means no lowered audio is left to hear.
     */
    private fun userChoseQuality() {
        autoEcoPending = false
        governor.onUserChoseQuality()
        publish { it.copy(degraded = false) }
        publishRuntime()
    }

    /**
     * Decides at the ECO edge whether Auto-Eco applies: an Eco voice exists for the book. v1.7.1: always on; the
     * stored `autoEco` switch is retired and reads true (SettingsRepository), so it is not consulted here.
     */
    private suspend fun autoEcoAllowed(): Boolean {
        val book = source?.book ?: return false
        val s = settings()
        return ProfileResolver.profile(EngineKind.ECO, book.language, s, installedModels()) != null
    }

    private fun markPaused() {
        pausedAt = clock()
        idleJob?.cancel()
        val at = pausedAt
        idleJob = scope.launch {
            delay(idleReleaseMs)
            inbox.trySend(Msg.IdleTimeout(at))
        }
    }

    private fun cancelIdleRelease() {
        idleJob?.cancel()
        idleJob = null
    }

    /**
     * The one restart path (§3.3). [prepare] runs between the join and the new producer, for an engine (re)load;
     * it returns false after reporting its own failure. While paused, the restart keeps the state PAUSED.
     */
    private suspend fun restartAt(ref: SegmentRef, status: PlaybackStatus, prepare: (suspend () -> Boolean)? = null) {
        val runEpoch = epoch.incrementAndGet()
        degradedMarks.clear() // the new run reports its own level from its first segment
        publish { it.copy(status = if (playWhenReady) status else PlaybackStatus.PAUSED, current = ref, error = null) }
        // Silence first: the join waits for a running native call, which cannot be interrupted, and the old sentence
        // must not be heard meanwhile. Whatever the old producer still sends is dropped by its epoch.
        sink.pauseAndFlush(runEpoch)
        producer?.cancel()
        joinProducer()
        producerFinished = false
        sleepStop = false
        halted = false
        sleep.retarget(ref)
        if (prepare != null && !prepare()) return
        if (stopsRequested.value > stopsHandled) return // a Stop is next in line: no run only to cancel it
        // Before the producer starts, so the cast is never read from two places at once.
        narration = resolveNarration()
        publishRuntime()
        val run = SynthesisPipeline.Run(
            epoch = runEpoch,
            from = ref,
            source = source ?: return,
            profile = profile ?: return fail(PlaybackError.NO_MODEL),
            params = params ?: return fail(PlaybackError.NO_MODEL),
            sampleRate = sampleRate,
            pauseScale = pauseScale,
            preset = preset,
        )
        producer = pipeline.start(scope, run, isCurrent = { it == epoch.get() }) { inbox.trySend(Msg.Producer(it)) }
        if (playWhenReady) sink.play()
    }

    /** Resolves and loads the engine for [target]; returns the error instead of throwing. */
    private suspend fun prepareEngine(target: EngineKind, reportFailure: Boolean = true): PlaybackError? {
        val book = source?.book ?: return PlaybackError.NO_MODEL
        val s = settings()
        val error = run {
            val p = ProfileResolver.profile(target, book.language, s, installedModels()) ?: return@run PlaybackError.NO_MODEL
            val engine = try {
                showingStop { host.acquire(p) }
            } catch (e: EngineLoadException) {
                Log.w(TAG, "cannot load ${p.modelId}: ${e.message}")
                return@run e.error
            }
            kind = target
            profile = p
            params = ProfileResolver.params(target, book.language, s, speed ?: s.speed)
            sampleRate = engine.sampleRate
            sink.reconfigure(engine.sampleRate)
            pauseScale = s.pauseScale
            preset = s.prosodyPreset
            publish { it.copy(engine = target) }
            publishRuntime()
            null
        }
        if (error != null && reportFailure) fail(error)
        return error
    }

    /**
     * Ends the current run: no producer, nothing queued. Silence, [show] (the state the run ends in) and the place come
     * first, as in [restartAt]: the join waits for a running native call, and neither the ear nor the UI should. Whatever
     * that call still sends is dropped by its epoch, and the producer is cancelled before anyone can act on the new state,
     * so an engine released on IDLE is not loaded again by it.
     */
    private suspend fun halt(show: () -> Unit = {}) {
        val e = epoch.incrementAndGet()
        degradedMarks.clear()
        sink.pauseAndFlush(e)
        producer?.cancel()
        show()
        publishRuntime()
        positions.flush()
        joinProducer()
    }

    private suspend fun joinProducer() {
        producer?.let { showingStop { it.join() } }
        producer = null
    }

    /**
     * Runs [wait], which a native call can hold up for seconds, and shows a Stop that arrives meanwhile at once. Only the
     * state and the place are handled early; the rest of the Stop is done by its own message, in order.
     */
    private suspend fun <T> showingStop(wait: suspend () -> T): T = coroutineScope {
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            stopsRequested.first { it > stopsHandled }
            stopShown = true
            publish { it.copy(degraded = false) }
            publishRuntime()
            positions.flush()
        }
        try {
            wait()
        } finally {
            watch.cancel()
        }
    }

    private suspend fun finish() {
        playWhenReady = false
        halt { publish { it.copy(status = PlaybackStatus.ENDED, bufferedMs = 0, degraded = false) } }
        ring.clear()
    }

    private suspend fun fail(error: PlaybackError) {
        playWhenReady = false
        halt { publish { it.copy(status = PlaybackStatus.ERROR, error = error, bufferedMs = 0, degraded = false) } }
        ring.clear()
    }

    /** PREPARING, PLAYING, BUFFERING or PAUSED: a run exists that a skip or switch must restart. */
    private fun engaged(): Boolean = _state.value.status in ACTIVE || _state.value.status == PlaybackStatus.PAUSED

    private inline fun publish(transform: (PlaybackState) -> PlaybackState) = _state.update { old ->
        transform(old).let { if (stopShown) it.copy(status = PlaybackStatus.IDLE, error = null, bufferedMs = 0) else it }
    }

    /** Spec v3 A3: the runtime readout, rebuilt from the actor's own state. */
    private fun publishRuntime() {
        val k = kind
        val degraded = _state.value.degraded
        val reason = when {
            autoEcoActive -> DowngradeReason.of(autoEcoCause)
            // Like the chip, the reason follows the ear: lowered audio being heard, not the level synthesis runs at.
            k == EngineKind.QUALITY && degraded -> DowngradeReason.of(governor.cause())
            else -> DowngradeReason.NONE
        }
        _runtime.value = EffectivePlaybackState(
            effectiveEngine = k,
            effectiveNarrationMode = if (k == EngineKind.QUALITY) narration else VoiceCastMode.SINGLE_VOICE,
            governorLevel = lastLevel,
            degraded = degraded,
            downgradeReason = reason,
            prosodyPreset = preset,
        )
    }

    /** Whether the current book is heard in many voices on [kind]; a failed read is reported as one voice. */
    private suspend fun resolveNarration(): VoiceCastMode {
        val book = source?.book ?: return VoiceCastMode.SINGLE_VOICE
        val k = kind ?: return VoiceCastMode.SINGLE_VOICE
        if (k != EngineKind.QUALITY) return VoiceCastMode.SINGLE_VOICE
        val voice = params?.takeIf { profile?.kind == k }?.voiceId ?: settings().voiceFor(k, book.language)
        return try {
            cast.narration(book, k, voice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "cannot read the voice cast: ${e.message}")
            VoiceCastMode.SINGLE_VOICE
        }
    }

    companion object {
        private const val TAG = "PlaybackEngine"

        /** Governor v2 §2.6 markers: `adb logcat -s DinleGovernor:I`. */
        private const val GOVERNOR_TAG = "DinleGovernor"

        private fun SegmentRef.tag(): String = "c${chapterIndex}s$segmentIndex"

        /** §3.4: release the native model after this long paused. */
        const val IDLE_RELEASE_MS: Long = 5 * 60_000

        /** Phase 5: resuming after a pause longer than this replays the current sentence from its start. */
        const val REPLAY_AFTER_PAUSE_MS: Long = 10_000

        /** The statuses that hold the foreground service and the wake lock (§3.3). */
        val ACTIVE: Set<PlaybackStatus> = setOf(PlaybackStatus.PREPARING, PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING)
    }
}
