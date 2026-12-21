package app.dinle.ui

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** A UI language is a `values-*` folder, an [AppLanguage] and a `locales_config` line; none may be forgotten. */
class LocaleDiscoveryTest {
    @Test fun foldersMapToLanguageTags() {
        assertEquals("tr", localeTag("values-tr"))
        assertEquals("id", localeTag("values-in"))
        assertEquals("he", localeTag("values-iw"))
        assertEquals("pt-BR", localeTag("values-pt-rBR"))
        assertEquals("sr-Latn", localeTag("values-b+sr+Latn"))
    }

    /** Night and API-level folders hold no strings, so they are not languages. */
    @Test fun onlyTranslationsAreFound() {
        assertEquals("en", ALL_LOCALES.first())
        assertTrue(ALL_LOCALES.containsAll(listOf("tr", "es", "de")))
        assertTrue(ALL_LOCALES.none { it.startsWith("night") || it.startsWith("v31") })
    }

    @Test fun thePickerOffersExactlyTheShippedTranslations() {
        assertEquals(ALL_LOCALES.toSet(), AppLanguage.entries.mapNotNull { it.tag }.toSet())
    }

    @Test fun theSystemLanguagePageOffersTheSameLanguages() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/locales_config.xml"))
        val nodes = doc.documentElement.getElementsByTagName("locale")
        val listed = (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }
        assertEquals(ALL_LOCALES.toSet(), listed.toSet())
    }

    /** The two lists are independent, but a language in both goes by one name. */
    @Test fun uiAndBookLanguagesShareTheirEndonyms() {
        AppLanguage.entries.forEach { ui ->
            assertEquals(ui.name, ui.tag == null, ui.endonym == null)
            BookLanguage.entries.firstOrNull { it.tag == ui.tag }?.let { assertEquals(LanguageProfile.of(it).endonym, ui.endonym) }
        }
    }
}
