package app.dinle.ui.settings

import app.dinle.core.model.BookLanguage
import app.dinle.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LanguageChoicesTest {
    private fun choices(current: AppLanguage, query: String = "", ui: Locale = Locale.ENGLISH) =
        languageChoices(appLanguageOptions("System default"), current, query, ui)

    private fun found(query: String, ui: Locale = Locale.ENGLISH) = choices(AppLanguage.SYSTEM, query, ui).map { it.language }

    @Test fun systemThenTheCurrentLanguageThenTheRestByTheirOwnName() {
        assertEquals(
            listOf(
                AppLanguage.SYSTEM, AppLanguage.TR, AppLanguage.ID, AppLanguage.CS, AppLanguage.DA, AppLanguage.DE, AppLanguage.EN,
                AppLanguage.ES, AppLanguage.FR, AppLanguage.HR, AppLanguage.IT, AppLanguage.HU, AppLanguage.NL,
                AppLanguage.PL, AppLanguage.PT, AppLanguage.RO, AppLanguage.FI, AppLanguage.SV,
                AppLanguage.VI, AppLanguage.RU, AppLanguage.UK, AppLanguage.AR, AppLanguage.HI,
            ),
            choices(AppLanguage.TR).map { it.language },
        )
    }

    @Test fun onSystemDefaultNothingIsPinnedTwice() {
        assertEquals(
            listOf(
                AppLanguage.SYSTEM, AppLanguage.ID, AppLanguage.CS, AppLanguage.DA, AppLanguage.DE, AppLanguage.EN, AppLanguage.ES,
                AppLanguage.FR, AppLanguage.HR, AppLanguage.IT, AppLanguage.HU, AppLanguage.NL, AppLanguage.PL,
                AppLanguage.PT, AppLanguage.RO, AppLanguage.FI, AppLanguage.SV, AppLanguage.VI,
                AppLanguage.TR, AppLanguage.RU, AppLanguage.UK, AppLanguage.AR, AppLanguage.HI,
            ),
            choices(AppLanguage.SYSTEM).map { it.language },
        )
    }

    @Test fun findsByNativeNameWithoutAccentsOrCase() {
        assertEquals(listOf(AppLanguage.TR), found("turkce"))
        assertEquals(listOf(AppLanguage.TR), found(" TÜRKÇE "))
        assertEquals(listOf(AppLanguage.ES), found("espanol"))
        assertEquals(listOf(AppLanguage.UK), found("УКРАЇНСЬКА"))
        assertEquals(listOf(AppLanguage.RU), found("русск"))
        assertEquals(listOf(AppLanguage.HI), found("हिन्दी"))
        assertEquals(listOf(AppLanguage.HI), found("hindi"))
        assertEquals(listOf(AppLanguage.AR), found("العربية"))
        assertEquals(listOf(AppLanguage.AR), found("arabic"))
    }

    @Test fun findsByTheNameInTheUiLanguage() {
        assertEquals(listOf(AppLanguage.DE), found("german"))
        assertEquals(listOf(AppLanguage.DE), found("alem", Locale.forLanguageTag("es")))
        assertEquals(listOf(AppLanguage.EN), found("ingilizce", Locale.forLanguageTag("tr")))
        assertEquals(listOf(AppLanguage.EN), found("INGILIZCE", Locale.forLanguageTag("tr")))
    }

    @Test fun findsByIsoCode() {
        assertEquals(listOf(AppLanguage.TR), found("tr"))
        assertEquals(true, AppLanguage.ES in found("es"))
    }

    @Test fun aQueryFiltersThePinnedRowsToo() {
        assertEquals(listOf(AppLanguage.DE), choices(AppLanguage.TR, "deutsch").map { it.language })
        assertEquals(emptyList<AppLanguage>(), found("xyz"))
    }

    @Test fun aLocalizedNameThatRepeatsTheNativeOneIsDropped() {
        val rows = choices(AppLanguage.SYSTEM).associateBy { it.language }
        assertNull(rows.getValue(AppLanguage.SYSTEM).localizedName)
        assertNull(rows.getValue(AppLanguage.EN).localizedName)
        assertEquals("Turkish", rows.getValue(AppLanguage.TR).localizedName)
    }

    /** The same picker for a book: every readable language, no "System default", and its own search. */
    @Test fun bookLanguagesUseTheSamePicker() {
        fun books(query: String) = languageChoices(bookLanguageOptions, BookLanguage.TR, query, Locale.ENGLISH)
        assertEquals(BookLanguage.entries.toSet(), books("").map { it.language }.toSet())
        assertEquals(BookLanguage.TR, books("").first().language)
        assertEquals(listOf("Español"), books("spanish").map { it.name })
        assertEquals(emptyList<BookLanguage>(), books("system").map { it.language })
    }

    @Test fun aTurkishPhoneDefaultDoesNotChangeTheSearch() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(listOf(AppLanguage.EN), found("ENGLISH"))
            assertEquals(listOf(AppLanguage.EN), found("ENGLİSH"))
        } finally {
            Locale.setDefault(saved)
        }
    }
}
