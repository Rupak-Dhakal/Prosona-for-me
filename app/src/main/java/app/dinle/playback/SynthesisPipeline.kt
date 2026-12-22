package app.dinle.playback

import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlan
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.SynthesisParams
import app.dinle.tts.EngineLoadException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** §3.3 burst-then-idle bounds, in ms of buffered audio. */
data class Watermarks(val lowMs: Long, val highMs: Long) {
    companion object {
        fun forKind(kind: EngineKind): Watermarks = when (kind) {
            EngineKind.QUALITY -> Watermarks(lowMs = 20_000, highMs = 60_000)
            EngineKind.ECO -> Watermarks(lowMs = 8_000, highMs = 20_000)
        }
    }
}

/** What one producer run reports back to the actor. */
sealed interface ProducerEvent {
    val epoch: Int

    /** The book has no segment after the last one queued. */
    data class Finished(override val epoch: Int) : ProducerEvent

    data class Failed(override val epoch: Int, val error: PlaybackError, val cause: Throwable) : ProducerEvent

    /** From segment [from] on, the run synthesizes at governor [level] (§3.5); sent when it changes. */
    data class Applied(override val epoch: Int, val level: ResourceGovernor.Level, val from: SegmentRef) : ProducerEvent

    /** Pacing (governor v2 §2.3) turned on or off; inaudible, so it is only logged. [detail] is the governor's state. */
    data class Pacing(override val epoch: Int, val active: Boolean, val detail: String) : ProducerEvent

    /** An end-of-chapter sleep timer stopped the run before the next chapter. */
    data class SleepLimit(override val epoch: Int) : ProducerEvent
}

/**
 * The producer (§3.3): synthesizes segments ahead of the sink until [Watermarks.highMs] is buffered, then sleeps
 * until the buffer falls below [Watermarks.lowMs]. Bursts let the CPU idle (and cool) between them.
 * Inference itself runs on the tts-synth thread inside [EngineHost.synthesize]; this loop only orchestrates.
 *
 * Phase 5: before each segment it reads the [governor] level and looks in [ring] for PCM already made with the same
 * settings; [stopsBefore] is the end-of-chapter sleep timer.
 *
 * Governor v2: a level only changes `numSteps` (per call), never the engine profile, so the engine is acquired once
 * per run and never reloaded for quality. A worse level applies at the next sentence; a better one waits for the
 * start of a paragraph or heading, so a restore is not heard mid-paragraph. After each timed QUALITY segment the
 * governor gets a [ResourceGovernor.Sample]; while it says to pace, the producer rests between segments (a coroutine
 * delay, cancelled at once by a restart or halt, and only with ≥ 30 s buffered). The idle poll keeps the governor's
 * clocks moving between bursts.
 */
class SynthesisPipeline(
    private val host: EngineHost,
    private val sink: AudioSink,
    private val clock: () -> Long,
    private val governor: ResourceGovernor,
    private val ring: PlayedRing,
    private val stopsBefore: (SegmentRef) -> Boolean = { false },
    /** v1.2: what each segment is synthesized from (pronunciation rules); the stored speakText by default. */
    private val speech: SpeechPrep = SpeechPrep.STORED,
    /** v1.5.0: the multi-voice plan of a QUALITY sentence; null plans (the default) keep the single-voice path. */
    private val cast: CastVoicing = CastVoicing.NONE,
) {
    /** One producer run's fixed inputs. A change to any of them goes through PlaybackEngine.restartAt. */
    data class Run(
        val epoch: Int,
        val from: SegmentRef,
        val source: SegmentSource,
        val profile: EngineProfile,
        /** The user's params: [SynthesisParams.speed] is the user's speed, before the planner calibrates it. */
        val params: SynthesisParams,
        val sampleRate: Int,
        /** Spec v3: applied once, by the planner (trailing pauses), and to a multi-voice sentence's inner pauses. */
        val pauseScale: Float = 1f,
        val preset: ProsodyPreset = ProsodyPreset.DEFAULT,
    )

    /** Real-time factor of recent segments (synthesis time / audio time), smoothed; diagnostics only. */
    @Volatile
    var meanRtf: Double = 0.0
        private set

    /** The last pacing state reported. Kept across runs, or every skip would log "pace off". */
    private var pacingShown = false

    fun start(scope: CoroutineScope, run: Run, isCurrent: (epoch: Int) -> Boolean, onEvent: (ProducerEvent) -> Unit): Job =
        scope.launch {
            try {
                produce(run, isCurrent, onEvent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: EngineLoadException) {
                onEvent(ProducerEvent.Failed(run.epoch, e.error, e))
            } catch (e: Exception) {
                onEvent(ProducerEvent.Failed(run.epoch, PlaybackError.SYNTHESIS_FAILED, e))
            }
        }

    private suspend fun produce(run: Run, isCurrent: (Int) -> Boolean, onEvent: (ProducerEvent) -> Unit) {
        val kind = run.profile.kind
        val marks = Watermarks.forKind(kind)
        governor.onRunStart(kind, marks)
        val profile = run.profile // never changed by the governor: no reload for quality reasons
        cast.runStarted()
        var applied: ResourceGovernor.Level? = null
        var loaded = false
        var atBlockStart = true // the first segment of a run counts as a block start
        var timed = 0
        var ref: SegmentRef? = run.from
        while (ref != null) {
            if (sink.bufferedMs >= marks.highMs) {
                while (sink.bufferedMs >= marks.lowMs) {
                    governor.evaluate() // dwell, recovery and the pacing exit advance between bursts
                    delay(WATERMARK_POLL_MS)
                }
            }
            if (stopsBefore(ref)) {
                if (isCurrent(run.epoch)) onEvent(ProducerEvent.SleepLimit(run.epoch))
                return
            }
            // §3.5: the level is read here, between segments, so a change never lands mid-sentence. A better level
            // waits for a block start, so a restore is never heard in the middle of a paragraph.
            val wanted = governor.evaluate()
            val level = if (applied != null && wanted < applied && !atBlockStart) applied else wanted
            if (level != applied) {
                applied = level
                onEvent(ProducerEvent.Applied(run.epoch, level, ref))
            }
            val item = run.source.item(ref) ?: break
            val chapter = run.source.chapter(ref.chapterIndex)
            // Spec v3 §6: tempo and pauses are planned here, once per segment. The engine is given plan.ttsSpeed as
            // is, the sink plays plan.trailingPauseMs as is, and comma breaths are plan.commaPauseMs as is.
            val plan = ProsodyPlanner.plan(item.context, run.source.book.language, run.preset, run.params.speed, run.pauseScale)
            val params = ResourceGovernor.paramsFor(kind, run.params.copy(speed = plan.ttsSpeed), level)
            // v1.5.0 spec §3.3: QUALITY only (ECO reads in one voice); a null plan is the unchanged v1.4 path below.
            val voicing: List<SpeechSpan>? = if (kind == EngineKind.QUALITY) {
                cast.plan(CastRequest(run.source.book, chapter, ref, item.segment, kind, params.voiceId))
            } else {
                null
            }
            val text = if (voicing == null) speech.speakText(run.source.book, chapter, item.segment) else ""
            // v1.7.1: a single-voice sentence's comma clauses (empty: one call, exactly the earlier path).
            val clauses = if (voicing == null && text.isNotBlank()) sonaClauses(run, chapter, item, plan) else emptyList()
            val breathes = if (voicing == null) {
                CommaBreathStitcher.breathes(plan.commaPauseMs, clauses)
            } else {
                voicing.any { CommaBreathStitcher.breathes(plan.commaPauseMs, it.clauses) }
            }
            // The params hold the planned tempo, so a preset change never replays audio made at another speed.
            // A multi-voice buffer holds its inner pauses, so the pause scale is part of what it was made with, and a
            // buffer with comma breaths holds them, so their length is too (a sentence with none keeps its entry).
            val key = PcmKey(
                profile, params, voicing, if (voicing.isNullOrEmpty()) 1f else run.pauseScale,
                commaPauseMs = if (breathes) plan.commaPauseMs else 0,
            )
            var synthMs = -1L // stays -1 for ring hits and blank text: no sample, no rest
            val pcm = if (voicing == null) {
                if (text.isBlank()) {
                    ShortArray(0) // nothing to say (a lone symbol): keep the highlight step and the pause
                } else {
                    ring.take(ref, key) ?: run {
                        // Load before the clock starts: a multi-second load timed as synthesis would look like starvation.
                        if (!loaded) {
                            host.acquire(profile)
                            loaded = true
                        }
                        val started = clock()
                        // A running native call cannot be interrupted: sherpa-onnx calls back once, when the text is
                        // done, and Supertonic ignores the answer. So a restart waits for that call; its audio is then
                        // dropped (null), and the clauses after it are never started.
                        // Without breaths this is the one host.synthesize call with the whole text, as before.
                        val out = CommaBreathStitcher.speak(
                            host, profile, params, text, clauses, run.sampleRate, plan.commaPauseMs,
                        ) { !isCurrent(run.epoch) } ?: return
                        synthMs = clock() - started
                        out
                    }
                }
            } else if (voicing.isEmpty()) {
                ShortArray(0) // everything in it was a skipped cue: silent, still highlighted
            } else {
                ring.take(ref, key) ?: run {
                    if (!loaded) {
                        host.acquire(profile)
                        loaded = true
                    }
                    val started = clock()
                    // Same profile, a speaker id per span: never a reload (spec §1, zero ONNX reload).
                    val out = SpeechSpanSynthesizer.synthesize(
                        host, profile, params, voicing, run.sampleRate, run.pauseScale, plan.commaPauseMs,
                    ) { !isCurrent(run.epoch) } ?: return
                    synthMs = clock() - started
                    out
                }
            }
            // A late result of a superseded run must never reach the sink (it also drops stale epochs itself).
            if (!isCurrent(run.epoch)) return
            ring.put(ref, key, pcm)
            // The ring holds speech (and its comma breaths) only; the trailing pause travels with the chunk and is
            // re-planned on a replay.
            val chunk = PcmChunk(run.epoch, ref, item.segment.start, pcm, gapMs = plan.trailingPauseMs)
            sink.enqueue(chunk)
            // Comma breaths are real buffer the sink will play, so they count here, once; the trailing pause is added
            // separately below, never twice.
            val audioMs = pcm.size * 1000L / run.sampleRate
            if (synthMs >= 0 && audioMs > 0) {
                recordRtf(synthMs, audioMs)
                val bufferedAfter = sink.bufferedMs
                val added = audioMs + chunk.gapMs // the planned pause the sink will play: buffer this segment added
                governor.onSegment(
                    ResourceGovernor.Sample(kind, params.numSteps, synthMs, added, bufferedAfter, firstOfRun = timed++ == 0),
                )
                if (kind == EngineKind.QUALITY) {
                    val active = governor.pacingActive()
                    if (active != pacingShown) {
                        pacingShown = active
                        onEvent(ProducerEvent.Pacing(run.epoch, active, governor.describe()))
                    }
                    val rest = PacingPolicy.restMs(active, synthMs, bufferedAfter, marks.highMs)
                    if (rest > 0) delay(rest) // a coroutine delay: restartAt and halt cancel it at once
                }
            }
            atBlockStart = item.endsBlock || item.isHeading
            ref = run.source.next(ref)
        }
        if (isCurrent(run.epoch)) onEvent(ProducerEvent.Finished(run.epoch))
    }

    /**
     * v1.7.1: the comma clauses of a single-voice sentence, planned on its display text and each prepared like the whole
     * ([SpeechPrep.speakSpan]: pronunciation rules and the normalizer). Empty, at no cost, when the plan has no breath.
     */
    private suspend fun sonaClauses(run: Run, chapter: ChapterText, item: SegmentItem, plan: ProsodyPlan): List<String> {
        if (plan.commaPauseMs <= 0) return emptyList()
        val start = item.segment.start
        return CommaBreathStitcher.prepare(item.context.displayText, run.source.book.language) { a, b ->
            speech.speakSpan(run.source.book, chapter, start + a, start + b)
        }
    }

    /** Updates the rolling mean and returns this segment's RTF (null for an empty result). */
    private fun recordRtf(synthMs: Long, audioMs: Long): Double? {
        if (audioMs <= 0) return null
        val rtf = synthMs.toDouble() / audioMs
        meanRtf = if (meanRtf == 0.0) rtf else meanRtf * (1 - RTF_WEIGHT) + rtf * RTF_WEIGHT
        return rtf
    }

    companion object {
        const val WATERMARK_POLL_MS: Long = 250
        private const val RTF_WEIGHT = 0.2
    }
}
