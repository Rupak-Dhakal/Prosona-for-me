package app.dinle.locale

import android.app.LocaleManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import app.dinle.data.AppLanguage
import java.util.Locale

/** Where the app language lives: the framework's per-app locale (API 33+) or our own copy (older phones). */
interface AppLocaleStore {
    fun read(): AppLanguage

    fun write(language: AppLanguage)
}

/**
 * The in-app language picker's single entry point. On API 33+ the framework's per-app locale is the source of
 * truth, so the picker and the system "App languages" page always agree, and the framework recreates the Activity
 * itself. Older phones have no per-app locale: the choice is kept in [legacy], `MainActivity.attachBaseContext`
 * applies it, and the caller recreates the Activity. Neither path touches the playback service: an Activity
 * recreate is the same as a rotation for it.
 */
class AppLocaleController(
    /** The framework's per-app locale; null below API 33. */
    private val framework: AppLocaleStore?,
    private val legacy: AppLocaleStore,
) {
    /** True when the language is kept in our own store (and so must also be written to DataStore). */
    val isLegacy: Boolean get() = framework == null

    fun current(): AppLanguage = store().read()

    /** Applies [language]. Returns true when the caller must recreate the Activity for it to take effect. */
    fun apply(language: AppLanguage): Boolean {
        if (language == current()) return false
        store().write(language)
        return isLegacy
    }

    private fun store(): AppLocaleStore = framework ?: legacy

    companion object {
        private const val PREFS = "app_locale"
        private const val KEY_TAG = "language_tag"

        fun usesFrameworkLocales(sdkInt: Int): Boolean = sdkInt >= Build.VERSION_CODES.TIRAMISU

        fun create(context: Context): AppLocaleController {
            val app = context.applicationContext
            // The SDK check is inline (not usesFrameworkLocales) so lint can see the API 33 guard.
            val framework = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) FrameworkLocaleStore(app) else null
            return AppLocaleController(framework = framework, legacy = PrefsLocaleStore(prefs(app)))
        }

        /**
         * API < 33: the base context with the stored language applied, for `attachBaseContext`. It reads a plain
         * SharedPreferences value (not DataStore), so the Activity's start never waits on DataStore I/O.
         */
        // Safe in the Play bundle too: app/build.gradle.kts turns language splits off, so every install has every
        // language's strings and the picked one always has its resources.
        fun wrap(base: Context): Context {
            if (usesFrameworkLocales(Build.VERSION.SDK_INT)) return base
            val tag = PrefsLocaleStore(prefs(base)).read().tag ?: return base
            val config = Configuration(base.resources.configuration)
            config.setLocale(Locale.forLanguageTag(tag))
            return base.createConfigurationContext(config)
        }

        private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class FrameworkLocaleStore(context: Context) : AppLocaleStore {
        private val manager: LocaleManager = context.getSystemService(LocaleManager::class.java)

        override fun read(): AppLanguage = AppLanguage.fromLanguageTags(manager.applicationLocales.toLanguageTags())

        override fun write(language: AppLanguage) {
            manager.applicationLocales = language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        }
    }

    private class PrefsLocaleStore(private val prefs: SharedPreferences) : AppLocaleStore {
        override fun read(): AppLanguage = AppLanguage.fromLanguageTags(prefs.getString(KEY_TAG, null))

        override fun write(language: AppLanguage) {
            // commit(), not apply(): the Activity is recreated right after, and attachBaseContext reads this value.
            prefs.edit(commit = true) { if (language.tag == null) remove(KEY_TAG) else putString(KEY_TAG, language.tag) }
        }
    }
}
