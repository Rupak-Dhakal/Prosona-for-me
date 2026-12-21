package app.dinle.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLanguageTest {
    @Test fun tags() {
        assertNull(AppLanguage.SYSTEM.tag)
        assertEquals("en", AppLanguage.EN.tag)
        assertEquals("tr", AppLanguage.TR.tag)
        assertEquals("es", AppLanguage.ES.tag)
        assertEquals("de", AppLanguage.DE.tag)
    }

    @Test fun readsTheFirstLanguageOfAList() {
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("tr"))
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("tr-TR,en-US"))
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("TR"))
        assertEquals(AppLanguage.EN, AppLanguage.fromLanguageTags("en-US"))
        assertEquals(AppLanguage.EN, AppLanguage.fromLanguageTags("en_GB,tr"))
        assertEquals(AppLanguage.ES, AppLanguage.fromLanguageTags("es-419,en"))
        assertEquals(AppLanguage.DE, AppLanguage.fromLanguageTags("DE-AT"))
    }

    @Test fun emptyOrUnsupportedIsSystem() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags("fr-FR"))
    }

    @Test fun everyLanguageRoundTripsThroughItsTag() {
        AppLanguage.entries.forEach { assertEquals(it, AppLanguage.fromLanguageTags(it.tag)) }
    }
}
