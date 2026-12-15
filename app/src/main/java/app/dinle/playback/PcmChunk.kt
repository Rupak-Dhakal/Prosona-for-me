package app.dinle.playback

import app.dinle.core.model.SegmentRef

/**
 * One synthesized segment on its way to the sink. [epoch] fences restarts: the sink drops a chunk whose epoch is
 * not the current one (§3.3). [charStart] is the segment's display offset, which is what a position stores.
 *
 * [gapMs] is the silence played after [pcm]: the segment's trailing pause, already planned by :core's
 * ProsodyPlanner (spec v3 §6, pause scale included). The sink turns it into frames and applies nothing on top.
 */
class PcmChunk(
    val epoch: Int,
    val ref: SegmentRef,
    val charStart: Int,
    val pcm: ShortArray,
    val gapMs: Int,
)

/**
 * §3.3: the sink, not the model, plays the silence between segments, so it is exact whatever the engine emits.
 * Since spec v3 the length between segments comes from the chunk ([PcmChunk.gapMs]); [gapMs] here only sizes the
 * pause inside one multi-voice sentence (SpeechSpanSynthesizer).
 */
object GapPolicy {
    const val SENTENCE_MS: Int = 180
    const val BLOCK_MS: Int = 450
    const val HEADING_MS: Int = 700

    fun gapMs(endsBlock: Boolean, isHeading: Boolean, pauseScale: Float): Int {
        val base = when {
            isHeading -> HEADING_MS
            endsBlock -> BLOCK_MS
            else -> SENTENCE_MS
        }
        return (base * pauseScale.coerceIn(0.5f, 2.0f)).toInt()
    }

    /** The one ms→frames conversion for a trailing pause: rounded to the nearest frame, never negative. */
    fun framesFor(gapMs: Int, sampleRateHz: Int): Int =
        Math.round(gapMs.toDouble() * sampleRateHz / 1000.0).toInt().coerceAtLeast(0)
}
