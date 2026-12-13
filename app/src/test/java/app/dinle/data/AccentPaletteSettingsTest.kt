package app.dinle.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v1.6.1: the accent palette in DataStore, beside the app theme. */
class AccentPaletteSettingsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun <T> withStore(file: File, block: suspend (DataStore<Preferences>) -> T): T = runBlocking {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            block(store)
        } finally {
            job.cancelAndJoin() // one active DataStore per file: close before the next instance opens it
        }
    }

    private fun <T> withRepository(file: File, block: suspend (SettingsRepository) -> T): T = withStore(file) { block(SettingsRepository(it)) }

    @Test
    fun theDefaultIsTerracotta() {
        assertEquals(AccentPalette.TERRACOTTA, Settings().accentPalette)
        // An install from before v1.6.1: no accent_palette key at all.
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("app_theme")] = AppTheme.NIGHT.name } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(AccentPalette.TERRACOTTA, s.accentPalette)
        assertEquals(AppTheme.NIGHT, s.appTheme)
    }

    @Test
    fun everyAccentSurvivesANewDataStore() {
        AccentPalette.entries.forEach { accent ->
            val file = File(tmp.root, "settings_${accent.name}.preferences_pb")
            withRepository(file) { repo -> repo.update { it.copy(accentPalette = accent, appTheme = AppTheme.AMOLED) } }
            val s = withRepository(file) { it.settings.first() } // a fresh process reading the same file
            assertEquals(accent, s.accentPalette)
            assertEquals(AppTheme.AMOLED, s.appTheme)
        }
    }

    @Test
    fun theKeyHoldsTheEnumName() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(accentPalette = AccentPalette.DUSTY_PLUM) } }
        val raw = withStore(file) { store -> store.data.first()[stringPreferencesKey("accent_palette")] }
        assertEquals("DUSTY_PLUM", raw)
    }

    @Test
    fun anUnknownAccentFallsBackToTerracotta() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("accent_palette")] = "NEON_PINK" } }
        assertEquals(AccentPalette.TERRACOTTA, withRepository(file) { it.settings.first() }.accentPalette)
    }

    @Test
    fun changingTheAccentLeavesOtherSettingsAlone() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo ->
            repo.update { it.copy(appTheme = AppTheme.PAPER, readerTheme = ReaderTheme.SEPIA, fontScale = 1.3f) }
            repo.update { it.copy(accentPalette = AccentPalette.MUTED_TEAL) }
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(Settings(appTheme = AppTheme.PAPER, readerTheme = ReaderTheme.SEPIA, fontScale = 1.3f, accentPalette = AccentPalette.MUTED_TEAL), s)
    }
}
