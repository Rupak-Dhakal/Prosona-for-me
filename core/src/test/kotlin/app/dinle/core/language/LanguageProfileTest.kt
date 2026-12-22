package app.dinle.core.language

import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.prosody.TrailingMark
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

    /** No row falls back to a default by accident: the first four have real data everywhere it is per language. */
    @Test fun theShippedRowsAreComplete() {
        BookLanguage.entries.take(4).map(LanguageProfile::of).forEach {
            assertTrue("${it.language}", it.nonBreaking.isNotEmpty() && it.expansions.isNotEmpty())
            assertTrue("${it.language}", it.femaleNames().isNotEmpty() && it.maleNames().isNotEmpty() && it.speechVerbs().isNotEmpty())
            assertTrue("${it.language}", it.breathWords != null)
            assertTrue("${it.language}", it.previewLine != it.endonym && it.voiceTestLine != it.previewLine)
        }
    }

    /** Waves A and B: read by the main voice and named properly, but quiet wherever an ear audit or a word list is missing. */
    @Test fun theLaterRowsAreTierOne() {
        val rows = BookLanguage.entries.drop(4).map(LanguageProfile::of)
        assertEquals(18, rows.size)
        assertEquals(
            listOf(
                "Français", "Português", "Bahasa Indonesia", "Tiếng Việt", "Svenska", "Dansk", "Suomi", "Italiano", "Nederlands",
                "Polski", "Čeština", "Magyar", "Hrvatski", "Română", "Українська", "Русский", "हिन्दी",
                "العربية",
            ),
            rows.map { it.endonym },
        )
        rows.forEach {
            assertTrue("${it.language}", it.readBySupertonic && it.foldsExtraMarks && it.nonBreaking.isNotEmpty())
            assertNull("${it.language}", it.auditedVoices)
            assertNull("${it.language}", it.breathWords)
            assertTrue("${it.language}", (it.expansions.isEmpty() || it.language == BookLanguage.AR) && it.speechVerbs().isEmpty())
            assertTrue("${it.language}", VoiceCatalog.autoCastVoices(it.language).isEmpty())
            assertEquals("${it.language}", 3, setOf(it.endonym, it.previewLine, it.voiceTestLine).size)
            assertTrue("${it.language}", "Ada" in it.introduce("Ada") && it.introduce("Ada") != "Ada")
        }
    }

    /** The reader mirrors on this flag alone, so a language that reads from left to right must never pick it up. */
    @Test fun onlyArabicReadsRightToLeft() {
        assertEquals(22, BookLanguage.entries.size)
        assertEquals(listOf(BookLanguage.AR), BookLanguage.entries.filter { LanguageProfile.of(it).isRtl })
        assertFalse(LanguageProfile(BookLanguage.EN).isRtl)
        assertTrue(LanguageProfile(BookLanguage.EN, isRtl = true).isRtl)
    }

    @Test fun onlyCroatianHasNoPiperVoices() {
        assertEquals(listOf(BookLanguage.HR), BookLanguage.entries.filterNot { LanguageProfile.of(it).hasPiperVoices })
        assertEquals("pt-br", LanguageProfile.of(BookLanguage.PT).espeakVoice)
    }

    @Test fun waveAQuotesHandOverBetweenSpeechAndNarration() {
        fun rules(language: BookLanguage) = LanguageProsodyRules.of(language)
        val spoken = mapOf(
            BookLanguage.FR to "« Viens-tu ? »", BookLanguage.SV to "”Kommer du?”", BookLanguage.FI to "»Tuletko?»",
            BookLanguage.DA to "»Kommer du?«", BookLanguage.CS to "„Přijdeš?“", BookLanguage.PL to "„Idziesz?”",
            BookLanguage.IT to "«Vieni?»", BookLanguage.PT to "“Vens?”",
        )
        spoken.forEach { (language, text) ->
            assertEquals("$language", TrailingMark.QUESTION_OR_EXCLAMATION, rules(language).trailingMark(text))
            assertTrue("$language", rules(language).closesDialogue(text) && rules(language).opensDialogue(text))
        }
    }

    @Test fun eastSlavicQuotesDashesAndTrailingMarks() {
        for (language in listOf(BookLanguage.UK, BookLanguage.RU)) {
            val rules = LanguageProsodyRules.of(language)
            for (text in listOf("«Идёшь?»", "„Йдеш?“")) {
                assertEquals(TrailingMark.QUESTION_OR_EXCLAMATION, rules.trailingMark(text))
                assertTrue(text, rules.closesDialogue(text) && rules.opensDialogue(text))
            }
            assertTrue(rules.opensDialogue("— Привіт, — сказала вона."))
            assertEquals(TrailingMark.ELLIPSIS, rules.trailingMark("«Неужели?..»"))
            assertEquals(TrailingMark.ELLIPSIS, rules.trailingMark("Стій!.."))
            assertEquals(language.tag, LanguageProfile.of(language).espeakVoice)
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
