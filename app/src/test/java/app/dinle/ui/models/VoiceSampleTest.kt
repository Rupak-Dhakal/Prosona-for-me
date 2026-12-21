package app.dinle.ui.models

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.SpeechNormalizer
import app.dinle.core.text.TextCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0: the Voice Test samples that ModelsViewModel offers for the ES/DE ear audit. */
class VoiceSampleTest {
    private fun voiceSample(language: BookLanguage): String = LanguageProfile.of(language).voiceTestLine

    // As ModelsViewModel.speak prepares it.
    private fun spoken(language: BookLanguage): String =
        SpeechNormalizer.normalize(TextCleaner.clean(voiceSample(language)), language)

    @Test fun everyLanguageHasItsOwnSample() {
        assertEquals(BookLanguage.entries.size, BookLanguage.entries.map(::voiceSample).toSet().size)
    }

    @Test fun theSamplesCoverWhatTheAuditListensFor() {
        listOf("¿", "¡", "ñ", "Sr.", "1.º").forEach { assertTrue(it, it in voiceSample(BookLanguage.ES)) }
        listOf("ä", "ö", "ü", "ß", "z. B.", "3. Oktober").forEach { assertTrue(it, it in voiceSample(BookLanguage.DE)) }
    }

    @Test fun theEngineInputIsTheSpokenForm() {
        assertEquals("Vendrá mañana el Señor Núñez? Claro! Su niña cumple años el primero de mayo.", spoken(BookLanguage.ES))
        assertEquals(
            "Der 3. Oktober ist schön: Käthe hört zum Beispiel fröhliche Grüße von der Straße.",
            spoken(BookLanguage.DE),
        )
    }

    @Test fun switchingLanguageKeepsTheVoiceUnderAudit() {
        val before = VoiceTestState(modelId = "q", voiceId = 7, voiceCount = 10, numSteps = 4)
        val after = before.withLanguage(BookLanguage.DE)
        assertEquals(before.copy(language = BookLanguage.DE, text = voiceSample(BookLanguage.DE)), after)
    }
}
