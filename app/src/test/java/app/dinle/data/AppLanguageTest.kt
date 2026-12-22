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
        assertEquals("fr", AppLanguage.FR.tag)
        assertEquals("it", AppLanguage.IT.tag)
        assertEquals("pt", AppLanguage.PT.tag)
        assertEquals("ro", AppLanguage.RO.tag)
        assertEquals("sv", AppLanguage.SV.tag)
        assertEquals("da", AppLanguage.DA.tag)
        assertEquals("nl", AppLanguage.NL.tag)
        assertEquals("fi", AppLanguage.FI.tag)
        assertEquals("pl", AppLanguage.PL.tag)
        assertEquals("cs", AppLanguage.CS.tag)
        assertEquals("hu", AppLanguage.HU.tag)
        assertEquals("hr", AppLanguage.HR.tag)
        assertEquals("id", AppLanguage.ID.tag)
        assertEquals("vi", AppLanguage.VI.tag)
        assertEquals("uk", AppLanguage.UK.tag)
        assertEquals("ru", AppLanguage.RU.tag)
        assertEquals("hi", AppLanguage.HI.tag)
        assertEquals("ar", AppLanguage.AR.tag)
    }

    @Test fun readsTheFirstLanguageOfAList() {
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("tr"))
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("tr-TR,en-US"))
        assertEquals(AppLanguage.TR, AppLanguage.fromLanguageTags("TR"))
        assertEquals(AppLanguage.EN, AppLanguage.fromLanguageTags("en-US"))
        assertEquals(AppLanguage.EN, AppLanguage.fromLanguageTags("en_GB,tr"))
        assertEquals(AppLanguage.ES, AppLanguage.fromLanguageTags("es-419,en"))
        assertEquals(AppLanguage.DE, AppLanguage.fromLanguageTags("DE-AT"))
        assertEquals(AppLanguage.FR, AppLanguage.fromLanguageTags("fr-CA,en"))
        assertEquals(AppLanguage.IT, AppLanguage.fromLanguageTags("it-CH"))
        assertEquals(AppLanguage.PT, AppLanguage.fromLanguageTags("pt-BR"))
        assertEquals(AppLanguage.PT, AppLanguage.fromLanguageTags("pt-PT,en"))
        assertEquals(AppLanguage.RO, AppLanguage.fromLanguageTags("ro-MD"))
        assertEquals(AppLanguage.SV, AppLanguage.fromLanguageTags("sv-FI,fi"))
        assertEquals(AppLanguage.DA, AppLanguage.fromLanguageTags("da-DK"))
        assertEquals(AppLanguage.NL, AppLanguage.fromLanguageTags("nl-BE,fr"))
        assertEquals(AppLanguage.FI, AppLanguage.fromLanguageTags("fi-FI"))
        assertEquals(AppLanguage.PL, AppLanguage.fromLanguageTags("pl-PL"))
        assertEquals(AppLanguage.CS, AppLanguage.fromLanguageTags("cs-CZ,sk"))
        assertEquals(AppLanguage.HU, AppLanguage.fromLanguageTags("hu-HU"))
        assertEquals(AppLanguage.HR, AppLanguage.fromLanguageTags("hr-BA"))
        assertEquals(AppLanguage.ID, AppLanguage.fromLanguageTags("id-ID,en"))
        assertEquals(AppLanguage.ID, AppLanguage.fromLanguageTags("in_ID"))
        assertEquals(AppLanguage.VI, AppLanguage.fromLanguageTags("vi-VN"))
        assertEquals(AppLanguage.UK, AppLanguage.fromLanguageTags("uk-UA,ru"))
        assertEquals(AppLanguage.RU, AppLanguage.fromLanguageTags("ru-RU"))
        assertEquals(AppLanguage.HI, AppLanguage.fromLanguageTags("hi-IN,en"))
        assertEquals(AppLanguage.AR, AppLanguage.fromLanguageTags("ar-EG,en"))
        assertEquals(AppLanguage.AR, AppLanguage.fromLanguageTags("ar-SA"))
    }

    @Test fun emptyOrUnsupportedIsSystem() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromLanguageTags("ja-JP"))
    }

    @Test fun everyLanguageRoundTripsThroughItsTag() {
        AppLanguage.entries.forEach { assertEquals(it, AppLanguage.fromLanguageTags(it.tag)) }
    }
}
