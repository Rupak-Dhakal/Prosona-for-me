package app.dinle.playback

import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams

/**
 * v1.5.0 spec §3.3: reads a multi-voice sentence. Each span is one `synthesize` call on the SAME profile with only the
 * speaker id changed (`params.copy(voiceId = …)` is a per-call sherpa sid: no model reload, no new session). Buffers are
 * joined whole, so no span loses its tail, with [GAP_MS] of silence where the voice changes.
 *
 * Device fix 7: a span that ends a sentence or is a spoken cue ([SpeechSpan.pauseAfter]) is followed by the sink's own
 * sentence pause ([GapPolicy.SENTENCE_MS], scaled like every other). The engine's trailing silence is trimmed from each
 * buffer, so without this "OPHELIA." and her line ran together after a 55 ms breath and the line sounded hurried.
 *
 * v1.7.1: a span with [SpeechSpan.clauses] is read clause by clause in its own voice, with the planned comma breath
 * between them (CommaBreathStitcher). That breath is only ever inside a span: the joins between spans keep exactly the
 * gaps above, and the segment's trailing pause still comes once, from the sink.
 */
object SpeechSpanSynthesizer {
    /** The breath between two speakers: long enough to hear a new voice start, short enough not to read as a pause. */
    const val GAP_MS: Long = 55

    /** Null as soon as one span is cancelled (a restart); an empty plan gives an empty buffer. */
    suspend fun synthesize(
        host: EngineHost,
        profile: EngineProfile,
        params: SynthesisParams,
        spans: List<SpeechSpan>,
        sampleRate: Int,
        pauseScale: Float = 1f,
        /** ProsodyPlan.commaPauseMs, already final: 0 reads every span in one call. */
        commaPauseMs: Int = 0,
        isCancelled: () -> Boolean,
    ): ShortArray? {
        if (spans.isEmpty()) return ShortArray(0)
        val breath = (sampleRate * GAP_MS / 1000).toInt()
        val pause = (GapPolicy.gapMs(endsBlock = false, isHeading = false, pauseScale).toLong() * sampleRate / 1000).toInt()
        val parts = ArrayList<ShortArray>(spans.size * 2)
        var last: SpeechSpan? = null
        for (span in spans) {
            // Every span: the run's params (speed, steps, language) with only the speaker changed.
            val spanParams = params.copy(voiceId = span.voiceId)
            val pcm = CommaBreathStitcher.speak(host, profile, spanParams, span.text, span.clauses, sampleRate, commaPauseMs, isCancelled)
                ?: return null
            if (pcm.isEmpty()) continue
            val gap = when {
                last == null -> 0
                last.pauseAfter -> pause
                last.voiceId != span.voiceId -> breath
                else -> 0
            }
            if (gap > 0) parts += ShortArray(gap)
            parts += pcm
            last = span
        }
        val out = ShortArray(parts.sumOf { it.size })
        var at = 0
        for (p in parts) {
            p.copyInto(out, at)
            at += p.size
        }
        return out
    }
}
