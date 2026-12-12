package app.dinle.backup

import app.dinle.core.backup.BackupCodec
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupDecodeResult
import app.dinle.core.backup.BackupEnvelope
import app.dinle.core.backup.BackupPreferences
import app.dinle.data.AppTheme
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5.2 §2.6: the app theme in a backup's preferences, from Settings to .dinle.json text and back. */
class PreferencesBackupAppThemeTest {

    /** The .dinle.json text BackupRepository.exportLocked would write for [s] (no library rows). */
    private fun exportText(s: Settings): String = encode(
        BackupSnapshot.toBackupData(
            RoomRows(),
            PreferencesBackup.toBackup(s),
            readerPreferences = PreferencesBackup.toReaderBackup(s),
        ).data,
    )

    private fun encode(data: BackupData): String = BackupCodec.encode(
        BackupEnvelope(
            appVersion = "1.5.2",
            exportedAt = "2026-12-13T09:00:00Z",
            exportedAtEpochMs = 1_765_616_400_000L,
            includesEpubs = false,
            data = data,
        ),
    )

    private fun restore(current: Settings, text: String): Settings {
        val decoded = BackupCodec.decode(text)
        assertTrue("expected Ok, got $decoded", decoded is BackupDecodeResult.Ok)
        val prefs = (decoded as BackupDecodeResult.Ok).envelope.data.preferences!!
        return PreferencesBackup.applyPreferences(current, prefs)
    }

    @Test
    fun exportWritesTheThemeName() {
        AppTheme.entries.forEach { theme ->
            assertEquals(theme.name, PreferencesBackup.toBackup(Settings(appTheme = theme)).appTheme)
        }
    }

    /**
     * SYSTEM is a real choice, not "unset": the export names it, so restoring it over AMOLED goes back to SYSTEM
     * instead of being read as an older file that keeps the current theme. Settings() is also what an install that
     * never touched the setting reads (no app_theme key in DataStore).
     */
    @Test
    fun aSystemExportWritesSystemExplicitly() {
        listOf(Settings(), Settings(appTheme = AppTheme.SYSTEM)).forEach { exported ->
            val text = exportText(exported)
            assertTrue(text, text.contains(""""appTheme":"SYSTEM""""))
            assertEquals(AppTheme.SYSTEM, restore(Settings(appTheme = AppTheme.AMOLED), text).appTheme)
            assertEquals(AppTheme.SYSTEM, restore(Settings(appTheme = AppTheme.PAPER), text).appTheme)
        }
    }

    /** A v1.5.1-and-older file has no appTheme key at all: restoring it keeps whatever theme the phone has. */
    @Test
    fun aFileWithoutTheKeyKeepsTheCurrentTheme() {
        val exported = PreferencesBackup.toBackup(Settings(readerTheme = ReaderTheme.SEPIA)).copy(appTheme = null)
        val text = encode(BackupData(preferences = exported))
        assertFalse(text, text.contains("appTheme"))
        AppTheme.entries.forEach { current ->
            val restored = restore(Settings(appTheme = current), text)
            assertEquals(current, restored.appTheme)
            assertEquals(ReaderTheme.SEPIA, restored.readerTheme)
        }
    }

    /** §5.5: export, change the theme, restore → the exported theme is back. */
    @Test
    fun exportChangeRestoreBringsTheThemeBack() {
        AppTheme.entries.forEach { exported ->
            val text = exportText(Settings(appTheme = exported))
            AppTheme.entries.filter { it != exported }.forEach { changed ->
                assertEquals("$exported over $changed", exported, restore(Settings(appTheme = changed), text).appTheme)
            }
        }
    }

    /** A v1.3–v1.5.1 backup has no appTheme: the phone's current choice stays. */
    @Test
    fun aLegacyBackupKeepsTheCurrentTheme() {
        val legacy = BackupPreferences(readerTheme = "SEPIA", fontScale = 1.2)
        AppTheme.entries.forEach { current ->
            val restored = PreferencesBackup.applyPreferences(Settings(appTheme = current), legacy)
            assertEquals(current, restored.appTheme)
            assertEquals(ReaderTheme.SEPIA, restored.readerTheme)
        }
    }

    /** …and a fresh install restoring that legacy file stays on the default, SYSTEM. */
    @Test
    fun aLegacyBackupOnAFreshInstallIsSystem() {
        assertEquals(AppTheme.SYSTEM, PreferencesBackup.applyPreferences(Settings(), BackupPreferences(readerTheme = "NIGHT")).appTheme)
    }

    @Test
    fun anUnknownThemeNameFallsBackToSystem() {
        listOf("SOLARIZED", "", "amoled", "Night").forEach { name ->
            val restored = PreferencesBackup.applyPreferences(Settings(appTheme = AppTheme.AMOLED), BackupPreferences(appTheme = name))
            assertEquals("'$name'", AppTheme.SYSTEM, restored.appTheme)
        }
    }

    @Test
    fun theThemeDoesNotTouchOtherSettings() {
        val current = Settings(appTheme = AppTheme.PAPER, readerTheme = ReaderTheme.BLACK, fontScale = 1.4f)
        val restored = PreferencesBackup.applyPreferences(current, BackupPreferences(appTheme = "NIGHT"))
        assertEquals(current.copy(appTheme = AppTheme.NIGHT), restored)
    }

    @Test
    fun restoredAppThemeTable() {
        AppTheme.entries.forEach { assertEquals(it, PreferencesBackup.restoredAppTheme(it.name)) }
        assertEquals(AppTheme.SYSTEM, PreferencesBackup.restoredAppTheme("SEPIA"))
    }
}
