package app.dinle.core.language

import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.SentenceMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageProfileTest {
    @Test fun everyBookLanguageHasItsOwnProfile() {
        BookLanguage.entries.forEach { assertEquals(it, LanguageProfile.of(it).language) }
    }

    @Test fun theShippedRowsKeepTheirValues() {
        fun <T> column(value: (LanguageProfile) -> T): List<T> =
            listOf(BookLanguage.EN, BookLanguage.TR, BookLanguage.ES, BookLanguage.DE).map { value(LanguageProfile.of(it)) }

        assertEquals(listOf("English", "Türkçe", "Español", "Deutsch"), column { it.endonym })
        assertEquals(listOf("en-us", "tr", "es", "de"), column { it.espeakVoice })
        assertEquals(listOf(true, true, true, true), column { it.readBySupertonic })
        assertEquals(listOf(true, true, false, false), column { it.auditedVoices != null })
        assertEquals(listOf(SentenceMarks.EN, SentenceMarks.TR, SentenceMarks.ES, SentenceMarks.DE), column { it.sentenceMarks })
        assertEquals(listOf(false, false, true, true), column { it.foldsExtraMarks })
        assertEquals(listOf(false, false, true, true), column { it.joinsAbbreviationsForEspeak })
        assertEquals(listOf(false, false, false, true), column { it.lowercasesAfterOrdinalForEspeak })
        assertEquals(listOf(false, false, false, true), column { it.lowHighQuotes })
        assertEquals(
            listOf(
                listOf(BookLanguage.TR), listOf(BookLanguage.EN),
                listOf(BookLanguage.EN, BookLanguage.TR), listOf(BookLanguage.EN, BookLanguage.TR),
            ),
            column { it.nameFallbacks },
        )
        assertEquals(listOf("Page", "Sayfa", "Página", "Seite"), column { it.pageWord })
        assertEquals(listOf("Hello, I am Ada.", "Merhaba, ben Ada.", "Hola, soy Ada.", "Hallo, ich bin Ada."), column { it.introduce("Ada") })
    }

    /** No row falls back to a default by accident: these four have real data everywhere it is per language. */
    @Test fun theShippedRowsAreComplete() {
        BookLanguage.entries.map(LanguageProfile::of).forEach {
            assertTrue("${it.language}", it.nonBreaking.isNotEmpty() && it.expansions.isNotEmpty())
            assertTrue("${it.language}", it.femaleNames().isNotEmpty() && it.maleNames().isNotEmpty() && it.speechVerbs().isNotEmpty())
            assertTrue("${it.language}", it.breathWords != null)
            assertTrue("${it.language}", it.previewLine != it.endonym && it.voiceTestLine != it.previewLine)
        }
    }

    /** A language that is only a tag: named properly, and quiet wherever nothing is known about it. */
    @Test fun aLanguageWithoutARowGetsTheTierOneDefaults() {
        val profiles = LanguageProfiles.resolve(rows = emptyList())
        assertEquals(BookLanguage.entries.toSet(), profiles.keys)

        val tier1 = profiles.getValue(BookLanguage.ES)
        assertEquals("Español", tier1.endonym)
        assertEquals("es", tier1.espeakVoice)
        assertFalse(tier1.readBySupertonic)
        assertNull(tier1.auditedVoices)
        assertNull(tier1.breathWords)
        assertTrue(tier1.nonBreaking.isEmpty() && tier1.expansions.isEmpty() && tier1.romanKeywords.isEmpty())
        assertTrue(tier1.femaleNames().isEmpty() && tier1.maleNames().isEmpty() && tier1.speechVerbs().isEmpty())
        assertSame(SentenceMarks.DEFAULT, tier1.sentenceMarks)
        assertSame(LanguageProsodyRules.BASE, tier1.prosodyRules)
        assertSame(CommaBreathPlanner.QuoteMarks.BASE, tier1.breathQuotes)
        assertEquals("1.º", tier1.spellNumbers("1.º"))
        assertEquals("Ada", tier1.introduce("Ada"))
        assertEquals("Español", tier1.previewLine)
    }

    @Test fun aRowWinsOverTheDefaults() {
        val row = LanguageProfile(BookLanguage.DE, endonym = "Test")
        assertSame(row, LanguageProfiles.resolve(listOf(row)).getValue(BookLanguage.DE))
    }

    @Test fun onlyAuditedVoicesAreCastAutomatically() {
        BookLanguage.entries.forEach { language ->
            assertEquals("$language", VoiceCatalog.isAudited(language), VoiceCatalog.autoCastVoices(language).isNotEmpty())
        }
    }
}
