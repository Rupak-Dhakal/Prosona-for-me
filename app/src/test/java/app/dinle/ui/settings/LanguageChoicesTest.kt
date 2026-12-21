package app.dinle.ui.settings

import app.dinle.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class LanguageChoicesTest {
    private val names = mapOf(
        AppLanguage.SYSTEM to "System default",
        AppLanguage.EN to "English",
        AppLanguage.TR to "Türkçe",
        AppLanguage.ES to "Español",
        AppLanguage.DE to "Deutsch",
    )

    private fun choices(current: AppLanguage, query: String = "", ui: Locale = Locale.ENGLISH) =
        languageChoices(current, query, ui, names::getValue)

    private fun found(query: String, ui: Locale = Locale.ENGLISH) = choices(AppLanguage.SYSTEM, query, ui).map { it.language }

    @Test fun systemThenTheCurrentLanguageThenTheRestByTheirOwnName() {
        assertEquals(
            listOf(AppLanguage.SYSTEM, AppLanguage.TR, AppLanguage.DE, AppLanguage.EN, AppLanguage.ES),
            choices(AppLanguage.TR).map { it.language },
        )
    }

    @Test fun onSystemDefaultNothingIsPinnedTwice() {
        assertEquals(
            listOf(AppLanguage.SYSTEM, AppLanguage.DE, AppLanguage.EN, AppLanguage.ES, AppLanguage.TR),
            choices(AppLanguage.SYSTEM).map { it.language },
        )
    }

    @Test fun findsByNativeNameWithoutAccentsOrCase() {
        assertEquals(listOf(AppLanguage.TR), found("turkce"))
        assertEquals(listOf(AppLanguage.TR), found(" TÜRKÇE "))
        assertEquals(listOf(AppLanguage.ES), found("espanol"))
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
