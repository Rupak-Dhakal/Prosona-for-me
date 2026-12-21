package app.dinle.core.cast

import app.dinle.core.cast.CastFixtures.analyze
import app.dinle.core.cast.CastFixtures.chapter
import app.dinle.core.cast.CastFixtures.lines
import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0 minimal Persona for ES and DE: dash and quote dialogue, speech verbs and given names; no pronouns. */
class EsDeCastTest {
    private val spanish = chapter(
        0, BookLanguage.ES,
        "—Estoy cansada —dijo Ana—. ¿Seguimos mañana?",
        "—No —respondió Pedro—. Hoy terminamos el trabajo.",
        "—Como quieras —dijo Ana en voz baja.",
        "—Gracias por entenderlo —contestó Pedro.",
    )
    private val german = chapter(
        0, BookLanguage.DE,
        "„Komm herein“, sagte Anna und öffnete die Tür.",
        "„Danke“, antwortete Karl leise. „Es ist kalt draußen.“",
        "»Setz dich ans Feuer«, sagte Anna.",
        "»Gern«, erwiderte Karl.",
    )

    @Test
    fun spanishDashDialogueFindsBothSpeakers() {
        val result = analyze(BookLanguage.ES, spanish)
        assertEquals(CastStyle.PROSE, result.style)
        assertEquals(setOf("ana", "pedro"), result.characters.map { it.key }.toSet())
        assertEquals(VoiceGender.FEMALE, result.characters.first { it.key == "ana" }.gender)
        assertEquals(VoiceGender.MALE, result.characters.first { it.key == "pedro" }.gender)
    }

    @Test
    fun spanishSpeechResumesAfterTheClosingDash() {
        val result = analyze(BookLanguage.ES, spanish)
        val spoken = lines(result, spanish)
        assertTrue(spoken.toString(), spoken.any { it.startsWith("Ana: ") && "¿Seguimos mañana?" in it })
        assertFalse(spoken.toString(), spoken.any { "dijo Ana" in it })
    }

    @Test
    fun germanLowAndGuillemetQuotesFindBothSpeakers() {
        val result = analyze(BookLanguage.DE, german)
        assertEquals(CastStyle.PROSE, result.style)
        assertEquals(setOf("anna", "karl"), result.characters.map { it.key }.toSet())
        assertEquals(VoiceGender.FEMALE, result.characters.first { it.key == "anna" }.gender)
        assertEquals(VoiceGender.MALE, result.characters.first { it.key == "karl" }.gender)
        val spoken = lines(result, german)
        assertTrue(spoken.toString(), "Anna: „Komm herein“" in spoken)
        assertTrue(spoken.toString(), "Karl: »Gern«" in spoken)
    }

    @Test
    fun namesFallBackToEnglishThenTurkish() {
        assertEquals(VoiceGender.FEMALE, CastLexicon.givenNameGender("lucía", BookLanguage.ES))
        assertEquals(VoiceGender.MALE, CastLexicon.givenNameGender("jürgen", BookLanguage.DE))
        assertEquals(VoiceGender.FEMALE, CastLexicon.givenNameGender("ophelia", BookLanguage.DE))
        assertEquals(VoiceGender.MALE, CastLexicon.givenNameGender("mehmet", BookLanguage.ES))
        // EN and TR books do not read the Spanish or German lists.
        assertEquals(null, CastLexicon.givenNameGender("jürgen", BookLanguage.EN))
    }

    @Test
    fun provisionalVoicesAreSelectableButNeverAutoCast() {
        for (language in listOf(BookLanguage.ES, BookLanguage.DE)) {
            val profiles = VoiceCatalog.profiles(language)
            assertEquals(VoiceCatalog.VOICE_COUNT, profiles.size)
            assertEquals((0 until VoiceCatalog.VOICE_COUNT).toList(), profiles.map { it.id })
            assertTrue(VoiceCatalog.autoCastVoices(language).isEmpty())
            assertFalse(VoiceCatalog.isAudited(language))
        }
        assertTrue(VoiceCatalog.isAudited(BookLanguage.EN) && VoiceCatalog.isAudited(BookLanguage.TR))
        val members = listOf(CastMember("ana", VoiceGender.FEMALE, VoiceAgeTone.ADULT, 3, lockedVoice = null))
        assertTrue(VoiceCastAssigner.assign(BookLanguage.ES, members, narratorVoice = 1).isEmpty())
    }
}
