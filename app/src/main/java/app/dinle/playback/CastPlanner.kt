package app.dinle.playback

import app.dinle.core.cast.CastNames
import app.dinle.core.cast.CastSlice
import app.dinle.core.cast.CastSlices
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoicedRange
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.CastStamp
import app.dinle.data.cast.PlaybackCast

/** The global voice cast preferences (Settings) a book on INHERIT follows. */
data class CastDefaults(val mode: VoiceCastMode, val skipCues: Boolean)

/**
 * v1.5.0 spec §3.3: plans each QUALITY sentence. It answers null, the unchanged single-voice path, when the book's
 * effective mode is single voice, when the engine is ECO, or when nobody but an unchanged narrator speaks in the
 * sentence. Otherwise the sentence is cut into [CastSlices], each prepared with [SpeechPrep.speakSpan] (rules and
 * normalizer), and slices left with nothing to say are dropped (micro-spans). A spoken cue in capitals is title-cased
 * in the string handed to the engine only ("KING." is said "King.", not spelled), and a character's words that stop
 * without a sentence mark get a closing period there (device fix 7). The page never sees either.
 *
 * A book's cast is loaded once and kept while [generation] and the default narrator voice stay the same (every write through CastRepository bumps
 * it). At the start of each producer run the book row's [stamp] is compared too, which catches changes made outside
 * the repository (a restore, a re-index), and the global [defaults] are read again.
 */
class CastPlanner(
    /** The book's cast as heard with [Int] as the default narrator voice (it frees that voice first, if need be). */
    private val load: suspend (BookId, Int) -> PlaybackCast?,
    private val stamp: suspend (BookId) -> CastStamp?,
    private val generation: () -> Long,
    private val defaults: suspend () -> CastDefaults,
    private val speech: SpeechPrep,
) : CastVoicing {
    private class Loaded(
        val bookId: BookId,
        val narrator: Int,
        val generation: Long,
        val stamp: CastStamp?,
        val cast: PlaybackCast?,
        val defaults: CastDefaults,
    )

    @Volatile
    private var loaded: Loaded? = null

    @Volatile
    private var checkStamp = true

    /** Drops the loaded cast: the next sentence reads it again (a cast change heard at once). */
    fun invalidate() {
        loaded = null
    }

    override fun runStarted() {
        checkStamp = true
    }

    /** Persona only on QUALITY, in a book whose effective mode is multi-voice and that has someone to voice. */
    override suspend fun narration(book: Book, kind: EngineKind, narratorVoice: Int): VoiceCastMode {
        if (kind != EngineKind.QUALITY) return VoiceCastMode.SINGLE_VOICE
        val l = current(book.id, narratorVoice)
        val cast = l.cast ?: return VoiceCastMode.SINGLE_VOICE
        val voiced = effectiveMode(cast, l.defaults) == VoiceCastMode.MULTI_VOICE && cast.ranges.isNotEmpty()
        return if (voiced) VoiceCastMode.MULTI_VOICE else VoiceCastMode.SINGLE_VOICE
    }

    override suspend fun plan(request: CastRequest): List<SpeechSpan>? {
        if (request.kind != EngineKind.QUALITY) return null
        val l = current(request.book.id, request.narratorVoice)
        val cast = l.cast ?: return null
        if (effectiveMode(cast, l.defaults) != VoiceCastMode.MULTI_VOICE) return null
        val ranges = cast.ranges[request.ref].orEmpty()
        val narrator = cast.narratorVoice ?: request.narratorVoice
        if (ranges.isEmpty()) {
            // Nobody speaks here: the stored path, unless a narrator lock changes the voice of the whole sentence.
            if (narrator == request.narratorVoice) return null
            val text = speech.speakText(request.book, request.chapter, request.segment)
            return if (text.isBlank()) emptyList() else listOf(SpeechSpan(text, narrator))
        }
        val skip = cast.skipCues ?: l.defaults.skipCues
        val slices = CastSlices.slice(request.chapter.text, request.segment.start, request.segment.end, ranges, narrator, skip)
        return slices.mapNotNull { s ->
            val prepared = if (s.cues.isEmpty()) {
                speech.speakSpan(request.book, request.chapter, s.start, s.end)
            } else {
                speech.speakDisplay(request.book, speakableDisplay(request, s))
            }
            if (!prepared.any(Char::isLetterOrDigit)) return@mapNotNull null
            // Device fix 7: a character's words read on their own end like a sentence, or Supertonic rushes them.
            val text = if (isSpeech(ranges, s)) CastNames.closedSpeech(prepared) else prepared
            val pauseAfter = s.cues.isNotEmpty() || CastNames.endsSentence(request.chapter.text, s.start, s.end)
            SpeechSpan(text, s.voiceId, s.isSpeakerCue, pauseAfter)
        }
    }

    /** The book's own mode, or the global default for a book on INHERIT. */
    private fun effectiveMode(cast: PlaybackCast, defaults: CastDefaults): VoiceCastMode =
        cast.mode.takeIf { it != VoiceCastMode.INHERIT } ?: defaults.mode

    /** A character's words (not a cue, not narration): the slice lies on a speech range. */
    private fun isSpeech(ranges: List<VoicedRange>, s: CastSlice): Boolean =
        !s.isSpeakerCue && ranges.any { !it.isSpeakerCue && it.start < s.end && it.end > s.start }

    /** The slice's display text with its spoken cues title-cased for the engine ("KING." → "King."); same length. */
    private fun speakableDisplay(request: CastRequest, s: CastSlice): String {
        val text = request.chapter.text
        val out = StringBuilder(text.substring(s.start, s.end))
        for (cue in s.cues) {
            val from = cue.first.coerceIn(s.start, s.end)
            val to = (cue.last + 1).coerceIn(from, s.end)
            out.replace(from - s.start, to - s.start, CastNames.speakableCue(text.substring(from, to), request.book.language))
        }
        return out.toString()
    }

    private suspend fun current(bookId: BookId, narrator: Int): Loaded {
        val l = loaded
        if (l != null && l.bookId == bookId && l.narrator == narrator && l.generation == generation()) {
            if (!checkStamp) return l
            checkStamp = false
            val s = stamp(bookId)
            if (s == l.stamp) return Loaded(bookId, narrator, l.generation, s, l.cast, defaults()).also { loaded = it }
            return fresh(bookId, narrator, s)
        }
        checkStamp = false
        return fresh(bookId, narrator, stamp(bookId))
    }

    /** Reads the cast; the generation is read after, so a write [load] made itself (freeing the narrator) is counted. */
    private suspend fun fresh(bookId: BookId, narrator: Int, stamp: CastStamp?): Loaded {
        val cast = load(bookId, narrator)
        return Loaded(bookId, narrator, generation(), stamp, cast, defaults()).also { loaded = it }
    }
}
