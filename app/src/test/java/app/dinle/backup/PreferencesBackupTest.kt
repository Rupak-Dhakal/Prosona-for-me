package app.dinle.backup

import app.dinle.core.backup.BackupPreferences
import app.dinle.core.backup.BackupReaderPreferences
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.AppLanguage
import app.dinle.data.GovernorMode
import app.dinle.data.LibraryViewMode
import app.dinle.data.PageFlipMode
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import app.dinle.fonts.FontCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferencesBackupTest {
    private val custom = Settings(
        engine = EngineKind.ECO,
        qualityModelIds = mapOf(BookLanguage.EN to "supertonic"),
        ecoModelIds = mapOf(BookLanguage.TR to "piper-tr"),
        qualityVoiceIds = mapOf(BookLanguage.EN to 3),
        ecoVoiceIds = mapOf(BookLanguage.TR to 1),
        speed = 1.25f,
        pauseScale = 1.5f,
        fontScale = 1.1f,
        lineHeight = 1.8f,
        followAudio = false,
        autoEco = false,
        governorMode = GovernorMode.ADAPTIVE,
        readerTheme = ReaderTheme.SEPIA,
        appLanguage = AppLanguage.entries.last(),
        dailyGoalMinutes = 45,
        libraryViewMode = LibraryViewMode.SPINES,
    )

    @Test
    fun settingsToBackup() {
        val p = PreferencesBackup.toBackup(custom)
        assertEquals("SEPIA", p.readerTheme)
        assertEquals(1.1f, p.fontScale!!.toFloat())
        assertEquals(1.8f, p.lineHeight!!.toFloat())
        assertEquals(1.25, p.speechRate!!, 0.0)
        assertEquals(1.5, p.pauseScale!!, 0.0)
        assertEquals(false, p.followAudio)
        assertEquals(false, p.autoEco)
        assertEquals(true, p.saveBatteryByLoweringQuality)
        assertEquals(45, p.dailyGoalMinutes)
        assertEquals("SPINES", p.libraryViewMode)
        assertEquals("ECO", p.engine)
        assertEquals(mapOf("QUALITY" to mapOf("en" to 3), "ECO" to mapOf("tr" to 1)), p.voices)
    }

    @Test
    fun roundTripRestoresEverythingButDeviceFields() {
        val restored = PreferencesBackup.applyPreferences(Settings(), PreferencesBackup.toBackup(custom))
        // Model ids and the app language never travel.
        assertEquals(custom.copy(qualityModelIds = emptyMap(), ecoModelIds = emptyMap(), appLanguage = Settings().appLanguage), restored)
    }

    @Test
    fun nullFieldsLeaveSettingsAlone() {
        assertEquals(custom, PreferencesBackup.applyPreferences(custom, BackupPreferences()))
    }

    @Test
    fun unknownEnumNamesAreIgnored() {
        val p = BackupPreferences(readerTheme = "NEON", libraryViewMode = "SHELVES", engine = "TURBO", fontScale = 1.3)
        val restored = PreferencesBackup.applyPreferences(custom, p)
        assertEquals(custom.copy(fontScale = 1.3f), restored)
    }

    @Test
    fun outOfRangeNumbersAreIgnoredAndGoalIsClamped() {
        val p = BackupPreferences(
            fontScale = 9.0, lineHeight = 0.2, speechRate = Double.NaN, pauseScale = -1.0, dailyGoalMinutes = 10_000,
        )
        val restored = PreferencesBackup.applyPreferences(custom, p)
        assertEquals(custom.copy(dailyGoalMinutes = 180), restored)
        assertEquals(5, PreferencesBackup.applyPreferences(custom, BackupPreferences(dailyGoalMinutes = 0)).dailyGoalMinutes)
    }

    @Test
    fun saveBatteryMapsToGovernorMode() {
        assertEquals(
            GovernorMode.PREFER_QUALITY,
            PreferencesBackup.applyPreferences(custom, BackupPreferences(saveBatteryByLoweringQuality = false)).governorMode,
        )
    }

    // ---- v1.4 reader preferences (spec §7.2) ----

    private val sha = "d".repeat(64)
    private val reader = Settings(
        pageFlipMode = PageFlipMode.HORIZONTAL,
        fontId = "builtin:atkinson_hyperlegible",
        brightnessAuto = false,
        lightBrightness = 0.75f,
        darkBrightness = 0.01f,
        brightnessStripExpanded = false,
    )

    @Test
    fun readerPreferencesToBackup() {
        val p = PreferencesBackup.toReaderBackup(reader)
        assertEquals("HORIZONTAL", p.pageFlipMode)
        assertEquals("builtin:atkinson_hyperlegible", p.fontId)
        assertEquals(false, p.brightnessAuto)
        assertEquals(0.75f, p.lightBrightness!!.toFloat())
        assertEquals(0.01f, p.darkBrightness!!.toFloat())
    }

    @Test
    fun readerPreferencesRoundTripIncludingTheBrightnessFloor() {
        val restored = PreferencesBackup.applyReaderPreferences(Settings(), PreferencesBackup.toReaderBackup(reader), emptySet())
        // The strip's expanded state is a layout detail of this phone and does not travel.
        assertEquals(reader.copy(brightnessStripExpanded = true), restored)
        assertEquals(0.01f, restored.darkBrightness)
    }

    @Test
    fun nullReaderFieldsLeaveSettingsAlone() {
        assertEquals(reader, PreferencesBackup.applyReaderPreferences(reader, BackupReaderPreferences(), emptySet()))
    }

    @Test
    fun unknownPageFlipModeIsIgnored() {
        val p = BackupReaderPreferences(pageFlipMode = "CURL", brightnessAuto = true)
        assertEquals(reader.copy(brightnessAuto = true), PreferencesBackup.applyReaderPreferences(reader, p, emptySet()))
        // Enum names are matched exactly, never case-folded (Turkish-I safety).
        assertEquals(PageFlipMode.HORIZONTAL, PreferencesBackup.applyReaderPreferences(reader, BackupReaderPreferences(pageFlipMode = "vertical"), emptySet()).pageFlipMode)
    }

    @Test
    fun outOfRangeBrightnessIsIgnored() {
        listOf(0.0, 0.009, -0.5, 1.01, 2.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.MAX_VALUE).forEach { v ->
            val p = BackupReaderPreferences(lightBrightness = v, darkBrightness = v)
            assertEquals(v.toString(), reader, PreferencesBackup.applyReaderPreferences(reader, p, emptySet()))
        }
        val edges = PreferencesBackup.applyReaderPreferences(reader, BackupReaderPreferences(lightBrightness = 1.0, darkBrightness = 0.01), emptySet())
        assertEquals(1.0f, edges.lightBrightness)
        assertEquals(0.01f, edges.darkBrightness)
    }

    /** Edge case 5: a JSON-only restore from another phone, whose custom font this phone does not have. */
    @Test
    fun missingCustomFontFallsBackToLiterataSilently() {
        val p = BackupReaderPreferences(fontId = "custom:$sha")
        val restored = PreferencesBackup.applyReaderPreferences(reader, p, customFontShas = setOf("e".repeat(64)))
        assertEquals(FontCatalog.DEFAULT_ID, restored.fontId)
        assertEquals("builtin:literata", restored.fontId)
        assertEquals(reader.copy(fontId = FontCatalog.DEFAULT_ID), restored)
    }

    @Test
    fun presentCustomFontIsKept() {
        val restored = PreferencesBackup.applyReaderPreferences(reader, BackupReaderPreferences(fontId = "custom:$sha"), setOf(sha))
        assertEquals("custom:$sha", restored.fontId)
    }

    @Test
    fun unknownOrMalformedFontIdsFallBackToLiterata() {
        listOf("builtin:comic_sans", "builtin:", "builtin:LITERATA", "custom:", "custom", "", "literata", "BUILTIN:lora", "custom:$sha").forEach { id ->
            assertEquals(id, FontCatalog.DEFAULT_ID, PreferencesBackup.restoredFontId(id, emptySet()))
        }
        FontCatalog.builtIns.forEach { assertEquals(it.id, PreferencesBackup.restoredFontId(it.id, emptySet())) }
    }

    @Test
    fun v13PreferencesLeaveReaderSettingsAlone() {
        // A v1.3 file has no readerPreferences: applyPreferences alone never touches the v1.4 fields.
        assertEquals(reader, PreferencesBackup.applyPreferences(reader, BackupPreferences()))
    }

    @Test
    fun voicesMergePerKindAndKnownLanguageOnly() {
        val p = BackupPreferences(
            voices = mapOf("QUALITY" to mapOf("tr" to 2, "de" to 5, "ru" to 4), "ECO" to mapOf("tr" to -1), "TURBO" to mapOf("en" to 9)),
        )
        val restored = PreferencesBackup.applyPreferences(custom, p)
        // v1.8.0: "de" is a known language now; "ru" still is not.
        assertEquals(mapOf(BookLanguage.EN to 3, BookLanguage.TR to 2, BookLanguage.DE to 5), restored.qualityVoiceIds)
        assertEquals(mapOf(BookLanguage.TR to 1), restored.ecoVoiceIds)
    }
}
