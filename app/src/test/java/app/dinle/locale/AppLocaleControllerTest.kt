package app.dinle.locale

import app.dinle.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** API 33+ uses the framework's per-app locale (which recreates the Activity itself); older phones use our store. */
class AppLocaleControllerTest {
    private class FakeStore(var value: AppLanguage = AppLanguage.SYSTEM) : AppLocaleStore {
        var writes = 0
        override fun read(): AppLanguage = value
        override fun write(language: AppLanguage) {
            writes++
            value = language
        }
    }

    /** Every translation that came after English and Turkish, so a new one is covered without being listed here. */
    private val laterTranslations = AppLanguage.entries - setOf(AppLanguage.SYSTEM, AppLanguage.EN, AppLanguage.TR)

    @Test fun frameworkFromApi33() {
        assertFalse(AppLocaleController.usesFrameworkLocales(32))
        assertTrue(AppLocaleController.usesFrameworkLocales(33))
        assertTrue(AppLocaleController.usesFrameworkLocales(36))
    }

    @Test fun api33WritesTheFrameworkOnlyAndNeedsNoRecreate() {
        val framework = FakeStore(AppLanguage.EN)
        val legacy = FakeStore()
        val c = AppLocaleController(framework = framework, legacy = legacy)
        assertEquals(AppLanguage.EN, c.current())
        assertFalse(c.isLegacy)
        assertFalse(c.apply(AppLanguage.TR))
        assertEquals(AppLanguage.TR, framework.value)
        assertEquals(AppLanguage.TR, c.current())
        assertEquals(0, legacy.writes)
    }

    @Test fun legacyWritesItsStoreAndAsksForRecreate() {
        val legacy = FakeStore()
        val c = AppLocaleController(framework = null, legacy = legacy)
        assertTrue(c.isLegacy)
        assertTrue(c.apply(AppLanguage.TR))
        assertEquals(AppLanguage.TR, c.current())
        assertTrue(c.apply(AppLanguage.SYSTEM))
        assertEquals(AppLanguage.SYSTEM, legacy.value)
    }

    @Test fun api33PassesEveryLaterTranslationToTheFramework() {
        val framework = FakeStore()
        val legacy = FakeStore()
        val c = AppLocaleController(framework = framework, legacy = legacy)
        for (language in laterTranslations) {
            assertFalse(c.apply(language))
            assertEquals(language, framework.value)
            assertEquals(language, c.current())
        }
        assertEquals(0, legacy.writes)
    }

    @Test fun legacyStoresEveryLaterTranslationAndAsksForRecreate() {
        val legacy = FakeStore()
        val c = AppLocaleController(framework = null, legacy = legacy)
        for (language in laterTranslations) {
            assertTrue(c.apply(language))
            assertEquals(language, legacy.value)
            assertEquals(language, c.current())
        }
    }

    @Test fun pickingTheCurrentLanguageDoesNothing() {
        val legacy = FakeStore(AppLanguage.EN)
        val c = AppLocaleController(framework = null, legacy = legacy)
        assertFalse(c.apply(AppLanguage.EN))
        assertEquals(0, legacy.writes)
    }
}
