package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.Book
import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
import app.dinle.core.model.TextSegment
import app.dinle.core.tts.EngineKind

/**
 * One piece of a multi-voice sentence (v1.5.0 spec §3.3): the text the engine reads and the speaker it reads it in.
 * [pauseAfter]: the piece ends a sentence or is a spoken cue, so the next piece follows after a sentence pause, not
 * after the short breath of a voice change (device fix 7).
 */
data class SpeechSpan(val text: String, val voiceId: Int, val isSpeakerCue: Boolean = false, val pauseAfter: Boolean = false)

/** What the producer knows about the sentence it is about to synthesize. */
data class CastRequest(
    val book: Book,
    val chapter: ChapterText,
    val ref: SegmentRef,
    val segment: TextSegment,
    val kind: EngineKind,
    /** The run's speaker (the user's default voice for this engine and language). */
    val narratorVoice: Int,
)

/**
 * v1.5.0 spec §3.3: the multi-voice seam. A null plan means "read this sentence exactly as before" (single voice, ECO,
 * no speaker in it); a list, possibly empty when everything in it was skipped, is read span by span.
 */
fun interface CastVoicing {
    suspend fun plan(request: CastRequest): List<SpeechSpan>?

    /** A producer run starts (play, skip, restart): a chance to re-check what may have changed meanwhile. */
    fun runStarted() {}

    /**
     * Spec v3 A3: how [book] is heard on [kind] with [narratorVoice] as the run's speaker: MULTI_VOICE only when
     * [plan] would really voice characters. A runtime readout; it never writes the book's own choice.
     */
    suspend fun narration(book: Book, kind: EngineKind, narratorVoice: Int): VoiceCastMode = VoiceCastMode.SINGLE_VOICE

    companion object {
        /** v1.4 behavior: every sentence on the single-voice path. */
        val NONE: CastVoicing = CastVoicing { null }
    }
}
