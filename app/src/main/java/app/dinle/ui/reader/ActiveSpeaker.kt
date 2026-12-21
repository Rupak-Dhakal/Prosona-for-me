package app.dinle.ui.reader

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.SegmentRef
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.SentenceSpeaker

/**
 * Who the Listen stage's pill names. Derived in the UI layer from the cast store and what really plays
 * (PlaybackEngine.runtimeState), so neither the frozen contracts nor the playback actor carry it.
 */
sealed interface ActiveSpeaker {
    /** Persona: a character's words are heard (or were last heard) in voice [voiceId]. */
    data class Character(val name: String, val voiceId: Int?) : ActiveSpeaker

    /** Persona: narration, in the narrator's voice [voiceId]. */
    data class Narrator(val voiceId: Int?) : ActiveSpeaker

    /** Sona: one voice on [engine]; [voiceId] only when that voice pack has several speakers. */
    data class Sona(val engine: EngineKind, val voiceId: Int?) : ActiveSpeaker
}

/** A character of the book's cast as the pill needs it. */
data class SpeakerCharacter(val name: String, val voiceId: Int?)

/**
 * Whether the pill speaks for Persona. While this book is heard ([engaged]), only what really plays counts: Persona
 * stepped down to one voice (the lighter voice, no cast) reads as Sona. Before Play, the book's choice (or the global
 * default for a book on INHERIT), and only when the book has characters to voice.
 */
fun personaHeard(
    engaged: Boolean,
    runtimeMode: VoiceCastMode,
    bookMode: VoiceCastMode?,
    defaultMode: VoiceCastMode,
    hasCharacters: Boolean,
): Boolean = if (engaged) {
    runtimeMode == VoiceCastMode.MULTI_VOICE
} else {
    hasCharacters && (bookMode?.takeIf { it != VoiceCastMode.INHERIT } ?: defaultMode) == VoiceCastMode.MULTI_VOICE
}

/**
 * The speaker of sentence [ref]. In Persona, the first character line of the sentence that is not a speaker cue
 * ("KING."), else the narrator. The pill changes once per sentence: a speaker change inside one sentence is not shown.
 */
fun activeSpeaker(
    persona: Boolean,
    ref: SegmentRef?,
    spans: Map<SegmentRef, List<SentenceSpeaker>>,
    characters: Map<Long, SpeakerCharacter>,
    narratorVoice: Int?,
    sona: ActiveSpeaker.Sona,
): ActiveSpeaker {
    if (!persona) return sona
    val line = ref?.let(spans::get).orEmpty()
        .sortedBy { it.start }
        .firstNotNullOfOrNull { span -> characters[span.characterId]?.takeIf { !span.isCue } }
    return if (line != null) ActiveSpeaker.Character(line.name, line.voiceId) else ActiveSpeaker.Narrator(narratorVoice)
}
