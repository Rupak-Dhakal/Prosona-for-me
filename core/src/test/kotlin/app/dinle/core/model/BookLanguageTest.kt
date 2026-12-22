package app.dinle.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookLanguageTest {
    @Test
    fun theOrderIsAppendOnly() {
        assertEquals("en tr es de fr pt id vi sv da fi it nl pl cs hu hr ro uk ru hi ar", BookLanguage.entries.joinToString(" ") { it.tag })
    }

    @Test
    fun twoLetterTagsWithAnyRegionOrCase() {
        for (language in BookLanguage.entries) {
            for (tag in listOf(language.tag, language.tag.uppercase(), " ${language.tag}-XX ", "${language.tag}_xx")) {
                assertEquals(tag, language, BookLanguage.fromTag(tag))
            }
        }
        assertEquals(BookLanguage.PT, BookLanguage.fromTag("pt-BR"))
        for (tag in listOf("ar", "ara", "ar-SA", "ar-EG", "AR_eg")) assertEquals(tag, BookLanguage.AR, BookLanguage.fromTag(tag))
    }

    @Test
    fun threeLetterTagsBothWays() {
        val codes = mapOf(
            BookLanguage.EN to "eng", BookLanguage.TR to "tur", BookLanguage.ES to "spa", BookLanguage.DE to "ger deu",
            BookLanguage.FR to "fre fra", BookLanguage.PT to "por", BookLanguage.ID to "ind", BookLanguage.VI to "vie",
            BookLanguage.SV to "swe", BookLanguage.DA to "dan", BookLanguage.FI to "fin", BookLanguage.IT to "ita",
            BookLanguage.NL to "dut nld", BookLanguage.PL to "pol", BookLanguage.CS to "cze ces", BookLanguage.HU to "hun",
            BookLanguage.HR to "hrv", BookLanguage.RO to "rum ron", BookLanguage.UK to "ukr", BookLanguage.RU to "rus",
            BookLanguage.HI to "hin", BookLanguage.AR to "ara",
        )
        assertEquals(BookLanguage.entries.toSet(), codes.keys)
        codes.forEach { (language, list) -> list.split(' ').forEach { assertEquals(it, language, BookLanguage.fromTag(it)) } }
        assertEquals(BookLanguage.FR, BookLanguage.fromTag("FRA-ca"))
    }

    @Test
    fun anythingElseIsUnknown() {
        listOf(null, "", "und", "ua", "mr", "sa", "hif", "be", "bel", "xx", "english", "f").forEach { assertNull(it, BookLanguage.fromTag(it)) }
    }
}
