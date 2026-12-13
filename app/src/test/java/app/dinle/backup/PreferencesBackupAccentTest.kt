package app.dinle.backup

import app.dinle.core.backup.BackupCodec
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupDecodeResult
import app.dinle.core.backup.BackupEnvelope
import app.dinle.core.backup.BackupPreferences
import app.dinle.data.AccentPalette
import app.dinle.data.AppTheme
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.1: the accent palette in a backup's preferences, from Settings to .prosona.json text and back. */
class PreferencesBackupAccentTest {

    private fun exportText(s: Settings): String = encode(
        BackupSnapshot.toBackupData(
            RoomRows(),
            PreferencesBackup.toBackup(s),
            readerPreferences = PreferencesBackup.toReaderBackup(s),
        ).data,
    )

    private fun encode(data: BackupData): String = BackupCodec.encode(
        BackupEnvelope(
            appVersion = "1.6.1",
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
    fun exportWritesTheAccentName() {
        AccentPalette.entries.forEach { accent ->
            assertEquals(accent.name, PreferencesBackup.toBackup(Settings(accentPalette = accent)).accentPalette)
        }
        // TERRACOTTA is a real choice too: written explicitly, like SYSTEM for the app theme.
        assertTrue(exportText(Settings()).contains(""""accentPalette":"TERRACOTTA""""))
    }

    /** Export, change the accent, restore: the exported accent is back, and the app theme travels with it. */
    @Test
    fun exportChangeRestoreBringsTheAccentBack() {
        AccentPalette.entries.forEach { exported ->
            val text = exportText(Settings(appTheme = AppTheme.AMOLED, accentPalette = exported))
            AccentPalette.entries.filter { it != exported }.forEach { changed ->
                val restored = restore(Settings(accentPalette = changed), text)
                assertEquals("$exported over $changed", exported, restored.accentPalette)
                assertEquals(AppTheme.AMOLED, restored.appTheme)
            }
        }
    }

    /** A v1.3–v1.6.0 file has no key: it was made when terracotta was the only accent, so that look comes back. */
    @Test
    fun aLegacyBackupRestoresTerracotta() {
        val v160 = PreferencesBackup.toBackup(Settings(readerTheme = ReaderTheme.SEPIA, appTheme = AppTheme.NIGHT)).copy(accentPalette = null)
        val text = encode(BackupData(preferences = v160))
        assertFalse(text, text.contains("accentPalette"))
        AccentPalette.entries.forEach { current ->
            val restored = restore(Settings(accentPalette = current), text)
            assertEquals(AccentPalette.TERRACOTTA, restored.accentPalette)
            assertEquals(ReaderTheme.SEPIA, restored.readerTheme)
            assertEquals(AppTheme.NIGHT, restored.appTheme)
        }
        val v13 = BackupPreferences(readerTheme = "NIGHT", fontScale = 1.2)
        assertEquals(AccentPalette.TERRACOTTA, PreferencesBackup.applyPreferences(Settings(accentPalette = AccentPalette.CLARET_RED), v13).accentPalette)
    }

    @Test
    fun anUnknownAccentNameFallsBackToTerracotta() {
        listOf("NEON_PINK", "", "slate_blue", "Blue").forEach { name ->
            val restored = PreferencesBackup.applyPreferences(Settings(accentPalette = AccentPalette.MUTED_TEAL), BackupPreferences(accentPalette = name))
            assertEquals("'$name'", AccentPalette.TERRACOTTA, restored.accentPalette)
        }
    }

    @Test
    fun theAccentDoesNotTouchOtherSettings() {
        val current = Settings(appTheme = AppTheme.PAPER, readerTheme = ReaderTheme.BLACK, fontScale = 1.4f)
        val restored = PreferencesBackup.applyPreferences(current, BackupPreferences(accentPalette = "OCHRE_AMBER"))
        assertEquals(current.copy(accentPalette = AccentPalette.OCHRE_AMBER), restored)
    }

    @Test
    fun restoredAccentPaletteTable() {
        AccentPalette.entries.forEach { assertEquals(it, PreferencesBackup.restoredAccentPalette(it.name)) }
        assertEquals(AccentPalette.TERRACOTTA, PreferencesBackup.restoredAccentPalette(null))
        assertEquals(AccentPalette.TERRACOTTA, PreferencesBackup.restoredAccentPalette("SEPIA"))
    }
}
