package app.dinle.backup

import app.dinle.core.backup.BackupCodec
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupDecodeResult
import app.dinle.core.backup.BackupEnvelope
import app.dinle.core.backup.BackupPreferences
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A4: the Rhythm preset and the default narration (Sona / Persona) in a backup, from Settings to text and back. */
class PreferencesBackupProsodyTest {

    private val castDefaults: List<VoiceCastMode> = listOf(VoiceCastMode.SINGLE_VOICE, VoiceCastMode.MULTI_VOICE)

    private fun exportText(s: Settings): String = encode(
        BackupSnapshot.toBackupData(
            RoomRows(),
            PreferencesBackup.toBackup(s),
            readerPreferences = PreferencesBackup.toReaderBackup(s),
        ).data,
    )

    private fun encode(data: BackupData): String = BackupCodec.encode(
        BackupEnvelope(
            appVersion = "1.7.0",
            exportedAt = "2026-12-16T09:00:00Z",
            exportedAtEpochMs = 1_765_875_600_000L,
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
    fun exportWritesBothNames() {
        ProsodyPreset.entries.forEach { preset ->
            assertEquals(preset.name, PreferencesBackup.toBackup(Settings(prosodyPreset = preset)).prosodyPreset)
        }
        castDefaults.forEach { mode ->
            assertEquals(mode.name, PreferencesBackup.toBackup(Settings(defaultVoiceCastMode = mode)).defaultVoiceCastMode)
        }
        // The defaults are real choices too, written explicitly like the accent.
        val text = exportText(Settings())
        assertTrue(text.contains(""""prosodyPreset":"${ProsodyPreset.DEFAULT.name}""""))
        assertTrue(text.contains(""""defaultVoiceCastMode":"SINGLE_VOICE""""))
    }

    @Test
    fun exportChangeRestoreBringsBothBack() {
        ProsodyPreset.entries.forEach { preset ->
            castDefaults.forEach { mode ->
                val text = exportText(Settings(prosodyPreset = preset, defaultVoiceCastMode = mode))
                val changed = Settings(
                    prosodyPreset = ProsodyPreset.entries.first { it != preset },
                    defaultVoiceCastMode = castDefaults.first { it != mode },
                )
                val restored = restore(changed, text)
                assertEquals("$preset/$mode", preset, restored.prosodyPreset)
                assertEquals("$preset/$mode", mode, restored.defaultVoiceCastMode)
            }
        }
    }

    /** A v1.3–v1.6.2 file has neither key: this phone keeps its own Rhythm and narration default. */
    @Test
    fun aV162BackupKeepsTheLocalValues() {
        val v162 = PreferencesBackup.toBackup(Settings(readerTheme = ReaderTheme.SEPIA))
            .copy(prosodyPreset = null, defaultVoiceCastMode = null)
        val text = encode(BackupData(preferences = v162))
        assertFalse(text, text.contains("prosodyPreset"))
        assertFalse(text, text.contains("defaultVoiceCastMode"))
        ProsodyPreset.entries.forEach { preset ->
            castDefaults.forEach { mode ->
                val restored = restore(Settings(prosodyPreset = preset, defaultVoiceCastMode = mode), text)
                assertEquals(preset, restored.prosodyPreset)
                assertEquals(mode, restored.defaultVoiceCastMode)
                assertEquals(ReaderTheme.SEPIA, restored.readerTheme)
            }
        }
    }

    @Test
    fun anUnknownPresetKeepsTheLocalOne() {
        listOf("FUTURE_MODE", "", "calm", "Brisk").forEach { name ->
            val current = Settings(prosodyPreset = ProsodyPreset.BRISK)
            val restored = PreferencesBackup.applyPreferences(current, BackupPreferences(prosodyPreset = name))
            assertEquals("'$name'", current, restored)
        }
    }

    /** INHERIT is a per-book choice, never a global default; like any unknown name it leaves the default alone. */
    @Test
    fun anUnknownOrInheritCastDefaultKeepsTheLocalOne() {
        listOf("INHERIT", "CHORUS", "", "multi_voice").forEach { name ->
            val current = Settings(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
            val restored = PreferencesBackup.applyPreferences(current, BackupPreferences(defaultVoiceCastMode = name))
            assertEquals("'$name'", current, restored)
        }
    }

    @Test
    fun bothKeysTouchNothingElse() {
        val current = Settings(readerTheme = ReaderTheme.BLACK, fontScale = 1.4f)
        val restored = PreferencesBackup.applyPreferences(
            current,
            BackupPreferences(prosodyPreset = "NATURAL", defaultVoiceCastMode = "MULTI_VOICE"),
        )
        assertEquals(current.copy(prosodyPreset = ProsodyPreset.NATURAL, defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE), restored)
    }
}
