package app.dinle.ui.reader

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.SegmentRef
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.SentenceSpeaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveSpeakerTest {
    private val ref = SegmentRef(2, 5)
    private val sona = ActiveSpeaker.Sona(EngineKind.QUALITY, voiceId = 3)
    private val characters = mapOf(10L to SpeakerCharacter("Hamlet", 8), 11L to SpeakerCharacter("Ophelia", 4))

    @Test
    fun personaNamesTheFirstCharacterLineOfTheSentence() {
        val spans = mapOf(ref to listOf(SentenceSpeaker(30, 50, 11, false), SentenceSpeaker(5, 20, 10, false)))
        assertEquals(ActiveSpeaker.Character("Hamlet", 8), activeSpeaker(true, ref, spans, characters, narratorVoice = 1, sona = sona))
    }

    @Test
    fun aSpeakerCueIsNotTheSpeakerItNamesTheLineAfterIt() {
        val spans = mapOf(ref to listOf(SentenceSpeaker(0, 7, 10, isCue = true), SentenceSpeaker(8, 30, 11, false)))
        assertEquals(ActiveSpeaker.Character("Ophelia", 4), activeSpeaker(true, ref, spans, characters, 1, sona))
    }

    @Test
    fun aCueOnlyOrUnknownCharacterSentenceIsNarration() {
        val cueOnly = mapOf(ref to listOf(SentenceSpeaker(0, 7, 10, isCue = true)))
        assertEquals(ActiveSpeaker.Narrator(1), activeSpeaker(true, ref, cueOnly, characters, 1, sona))
        val unknown = mapOf(ref to listOf(SentenceSpeaker(0, 7, 99, false)))
        assertEquals(ActiveSpeaker.Narrator(1), activeSpeaker(true, ref, unknown, characters, 1, sona))
        assertEquals(ActiveSpeaker.Narrator(null), activeSpeaker(true, ref, emptyMap(), characters, null, sona))
        assertEquals(ActiveSpeaker.Narrator(1), activeSpeaker(true, null, emptyMap(), characters, 1, sona))
    }

    @Test
    fun sonaIgnoresTheCast() {
        val spans = mapOf(ref to listOf(SentenceSpeaker(5, 20, 10, false)))
        assertEquals(sona, activeSpeaker(false, ref, spans, characters, 1, sona))
    }

    @Test
    fun whileHeardOnlyTheRuntimeCountsSoAFallbackToOneVoiceReadsAsSona() {
        assertTrue(personaHeard(true, VoiceCastMode.MULTI_VOICE, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.SINGLE_VOICE, hasCharacters = false))
        // The book chose Persona, but the lighter voice or a missing cast reads it in one voice.
        assertFalse(personaHeard(true, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.MULTI_VOICE, VoiceCastMode.MULTI_VOICE, hasCharacters = true))
    }

    @Test
    fun beforePlayTheBookChoiceOrTheDefaultForInheritWithCharacters() {
        assertTrue(personaHeard(false, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.MULTI_VOICE, VoiceCastMode.SINGLE_VOICE, true))
        assertTrue(personaHeard(false, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.INHERIT, VoiceCastMode.MULTI_VOICE, true))
        assertTrue(personaHeard(false, VoiceCastMode.SINGLE_VOICE, null, VoiceCastMode.MULTI_VOICE, true))
        assertFalse(personaHeard(false, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.INHERIT, VoiceCastMode.SINGLE_VOICE, true))
        assertFalse(personaHeard(false, VoiceCastMode.SINGLE_VOICE, VoiceCastMode.MULTI_VOICE, VoiceCastMode.MULTI_VOICE, hasCharacters = false))
    }
}
