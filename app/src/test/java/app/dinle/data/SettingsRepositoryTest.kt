package app.dinle.data

import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import app.dinle.backup.PreferencesBackup
import app.dinle.core.backup.BackupPreferences
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.playback.ProfileResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The Quality speaker is stored per language (EN and TR apart) and survives a new DataStore on the same file. */
class SettingsRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun <T> withRepository(file: File, block: suspend (SettingsRepository) -> T): T = withStore(file) { block(SettingsRepository(it)) }

    private fun <T> withStore(file: File, block: suspend (DataStore<Preferences>) -> T): T = withStore(file, emptyList(), block)

    /** The store as the app opens it: with the one-time Sona default migration (A4). */
    private fun <T> withMigratedRepository(file: File, block: suspend (SettingsRepository) -> T): T =
        withStore(file, listOf(SonaDefaultMigration)) { block(SettingsRepository(it)) }

    private fun <T> withStore(
        file: File,
        migrations: List<DataMigration<Preferences>>,
        block: suspend (DataStore<Preferences>) -> T,
    ): T = runBlocking {
        val job = SupervisorJob()
        val store = PreferenceDataStoreFactory.create(migrations = migrations, scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            block(store)
        } finally {
            job.cancelAndJoin() // one active DataStore per file: close before the next instance opens it
        }
    }

    @Test
    fun qualitySpeakerIsPersistedPerLanguage() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo ->
            repo.update { it.withVoice(EngineKind.QUALITY, BookLanguage.EN, 7) }
            repo.update { it.withVoice(EngineKind.QUALITY, BookLanguage.TR, 3) }
            repo.update { it.withVoice(EngineKind.ECO, BookLanguage.EN, 1) }
        }
        val s = withRepository(file) { it.settings.first() } // a fresh process reading the same file
        assertEquals(7, s.voiceFor(EngineKind.QUALITY, BookLanguage.EN))
        assertEquals(3, s.voiceFor(EngineKind.QUALITY, BookLanguage.TR))
        assertEquals(1, s.voiceFor(EngineKind.ECO, BookLanguage.EN))
        assertEquals(0, s.voiceFor(EngineKind.ECO, BookLanguage.TR)) // never picked
    }

    @Test
    fun changingOneLanguageLeavesTheOtherAlone() {
        val file = File(tmp.root, "settings.preferences_pb")
        val s = withRepository(file) { repo ->
            repo.update { it.withVoice(EngineKind.QUALITY, BookLanguage.EN, 5).withVoice(EngineKind.QUALITY, BookLanguage.TR, 9) }
            repo.update { it.withVoice(EngineKind.QUALITY, BookLanguage.EN, 2) }
            repo.settings.first()
        }
        assertEquals(2, s.voiceFor(EngineKind.QUALITY, BookLanguage.EN))
        assertEquals(9, s.voiceFor(EngineKind.QUALITY, BookLanguage.TR))
    }

    @Test
    fun synthesisParamsCarryThePersistedSpeakerOfTheBooksLanguage() {
        val file = File(tmp.root, "settings.preferences_pb")
        val s = withRepository(file) { repo ->
            repo.update { it.withVoice(EngineKind.QUALITY, BookLanguage.EN, 6).withVoice(EngineKind.QUALITY, BookLanguage.TR, 8) }
            repo.settings.first()
        }
        assertEquals(6, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.EN, s, speed = 1.0f).voiceId)
        assertEquals(8, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.TR, s, speed = 1.0f).voiceId)
        assertEquals(BookLanguage.TR, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.TR, s, speed = 1.0f).language)
        assertEquals(0, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.EN, Settings(), speed = 1.0f).voiceId)
    }

    // ---- Governor v2 §2.6 ----

    @Test
    fun governorModeDefaultsToPreferQuality() { // S1: also what an install from before the key reads
        val file = File(tmp.root, "settings.preferences_pb")
        val s = withRepository(file) { it.settings.first() }
        assertEquals(GovernorMode.PREFER_QUALITY, s.governorMode)
    }

    @Test
    fun adaptiveIsNormalizedOnWriteSinceItsSwitchIsRetired() { // S2, v1.7.1
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(governorMode = GovernorMode.ADAPTIVE) } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(GovernorMode.PREFER_QUALITY, s.governorMode)
        assertEquals("PREFER_QUALITY", raw(file)[stringPreferencesKey("governor_mode")])
    }

    @Test
    fun anUnknownModeFallsBackToTheDefault() { // S3
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("governor_mode")] = "TURBO" } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(GovernorMode.PREFER_QUALITY, s.governorMode)
    }

    // ---- UI polish v1 §12.1: reader theme ----

    @Test
    fun readerThemeRoundTrips() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(readerTheme = ReaderTheme.SEPIA) } }
        assertEquals(ReaderTheme.SEPIA, withRepository(file) { it.settings.first() }.readerTheme)
        withRepository(file) { repo -> repo.update { it.copy(readerTheme = ReaderTheme.BLACK) } }
        assertEquals(ReaderTheme.BLACK, withRepository(file) { it.settings.first() }.readerTheme)
    }

    @Test
    fun aMissingReaderThemeIsAuto() {
        val file = File(tmp.root, "settings.preferences_pb")
        assertEquals(ReaderTheme.AUTO, withRepository(file) { it.settings.first() }.readerTheme)
    }

    @Test
    fun anUnknownReaderThemeIsAuto() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("reader_theme")] = "SPACE" } }
        assertEquals(ReaderTheme.AUTO, withRepository(file) { it.settings.first() }.readerTheme)
    }

    // ---- v1.5.2 §2.1: app theme ----

    @Test
    fun appThemeRoundTrips() {
        val file = File(tmp.root, "settings.preferences_pb")
        AppTheme.entries.forEach { theme ->
            withRepository(file) { repo -> repo.update { it.copy(appTheme = theme) } }
            assertEquals(theme, withRepository(file) { it.settings.first() }.appTheme)
        }
    }

    @Test
    fun appThemeIsStoredUnderAppThemeKey() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(appTheme = AppTheme.AMOLED) } }
        assertEquals("AMOLED", withStore(file) { it.data.first()[stringPreferencesKey("app_theme")] })
    }

    @Test
    fun aMissingAppThemeIsSystem() {
        val file = File(tmp.root, "settings.preferences_pb")
        // An install upgraded from v1.5.1: other keys written, app_theme never.
        withStore(file) { store -> store.edit { it[stringPreferencesKey("reader_theme")] = "SEPIA" } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(AppTheme.SYSTEM, s.appTheme)
        assertEquals(ReaderTheme.SEPIA, s.readerTheme)
    }

    @Test
    fun anUnknownAppThemeIsSystem() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("app_theme")] = "SOLARIZED" } }
        assertEquals(AppTheme.SYSTEM, withRepository(file) { it.settings.first() }.appTheme)
        withStore(file) { store -> store.edit { it[stringPreferencesKey("app_theme")] = "amoled" } }
        assertEquals(AppTheme.SYSTEM, withRepository(file) { it.settings.first() }.appTheme)
    }

    @Test
    fun appThemeIsIndependentOfReaderTheme() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(appTheme = AppTheme.NIGHT, readerTheme = ReaderTheme.PAPER) } }
        withRepository(file) { repo -> repo.update { it.copy(readerTheme = ReaderTheme.AUTO) } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(AppTheme.NIGHT, s.appTheme)
        assertEquals(ReaderTheme.AUTO, s.readerTheme)
    }

    @Test
    fun appLanguageRoundTrips() {
        val file = File(tmp.root, "settings.preferences_pb")
        assertEquals(AppLanguage.SYSTEM, withRepository(file) { it.settings.first() }.appLanguage) // a missing key
        withRepository(file) { repo -> repo.update { it.copy(appLanguage = AppLanguage.TR) } }
        assertEquals(AppLanguage.TR, withRepository(file) { it.settings.first() }.appLanguage)
        withRepository(file) { repo -> repo.update { it.copy(appLanguage = AppLanguage.EN) } }
        assertEquals(AppLanguage.EN, withRepository(file) { it.settings.first() }.appLanguage)
        withRepository(file) { repo -> repo.update { it.copy(appLanguage = AppLanguage.SYSTEM) } }
        assertEquals(AppLanguage.SYSTEM, withRepository(file) { it.settings.first() }.appLanguage)
    }

    @Test
    fun anUnknownAppLanguageIsSystem() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("app_language")] = "KLINGON" } }
        assertEquals(AppLanguage.SYSTEM, withRepository(file) { it.settings.first() }.appLanguage)
    }

    @Test
    fun dailyGoalIsClampedAndViewModeIsPersisted() {
        val file = File(tmp.root, "settings.preferences_pb")
        assertEquals(20, withRepository(file) { it.settings.first() }.dailyGoalMinutes) // default for old installs
        withRepository(file) { repo -> repo.update { it.copy(dailyGoalMinutes = 1, libraryViewMode = LibraryViewMode.SPINES) } }
        val low = withRepository(file) { it.settings.first() }
        assertEquals(5, low.dailyGoalMinutes)
        assertEquals(LibraryViewMode.SPINES, low.libraryViewMode)
        withRepository(file) { repo -> repo.update { it.copy(dailyGoalMinutes = 999) } }
        assertEquals(180, withRepository(file) { it.settings.first() }.dailyGoalMinutes)
    }

    // ---- v1.4 spec §6: reader preferences ----

    @Test
    fun readerPreferencesDefaults() { // also what a v1.3 install reads
        val file = File(tmp.root, "settings.preferences_pb")
        val s = withRepository(file) { it.settings.first() }
        assertEquals(PageFlipMode.VERTICAL, s.pageFlipMode)
        assertEquals("builtin:literata", s.fontId)
        assertTrue(s.brightnessAuto)
        assertEquals(0.6f, s.lightBrightness)
        assertEquals(0.3f, s.darkBrightness)
        assertTrue(s.brightnessStripExpanded)
    }

    @Test
    fun readerPreferencesRoundTrip() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo ->
            repo.update {
                it.copy(
                    pageFlipMode = PageFlipMode.HORIZONTAL,
                    fontId = "custom:" + "ab".repeat(32),
                    brightnessAuto = false,
                    lightBrightness = 0.85f,
                    darkBrightness = 0.05f,
                    brightnessStripExpanded = false,
                )
            }
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(PageFlipMode.HORIZONTAL, s.pageFlipMode)
        assertEquals("custom:" + "ab".repeat(32), s.fontId)
        assertFalse(s.brightnessAuto)
        assertEquals(0.85f, s.lightBrightness)
        assertEquals(0.05f, s.darkBrightness)
        assertFalse(s.brightnessStripExpanded)
    }

    @Test
    fun readerPreferencesUseTheSpecKeys() { // the keys are a contract (spec §6): backups and old installs rely on them
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store ->
            store.edit {
                it[stringPreferencesKey("page_flip_mode")] = "HORIZONTAL"
                it[stringPreferencesKey("font_id")] = "builtin:alice"
                it[booleanPreferencesKey("brightness_auto")] = false
                it[floatPreferencesKey("light_brightness")] = 0.7f
                it[floatPreferencesKey("dark_brightness")] = 0.2f
                it[booleanPreferencesKey("brightness_strip_expanded")] = false
            }
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(PageFlipMode.HORIZONTAL, s.pageFlipMode)
        assertEquals("builtin:alice", s.fontId)
        assertFalse(s.brightnessAuto)
        assertEquals(0.7f, s.lightBrightness)
        assertEquals(0.2f, s.darkBrightness)
        assertFalse(s.brightnessStripExpanded)
    }

    @Test
    fun brightnessIsClampedOnWrite() {
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(lightBrightness = 0f, darkBrightness = 7f) } }
        val stored = withStore(file) { it.data.first() }
        assertEquals(0.01f, stored[floatPreferencesKey("light_brightness")])
        assertEquals(1.0f, stored[floatPreferencesKey("dark_brightness")])
        withRepository(file) { repo -> repo.update { it.copy(lightBrightness = Float.NaN, darkBrightness = -0.5f) } }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(0.6f, s.lightBrightness) // NaN is the default
        assertEquals(0.01f, s.darkBrightness)
    }

    @Test
    fun brightnessIsClampedOnRead() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store ->
            store.edit {
                it[floatPreferencesKey("light_brightness")] = 0f
                it[floatPreferencesKey("dark_brightness")] = Float.NaN
            }
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(0.01f, s.lightBrightness)
        assertEquals(0.3f, s.darkBrightness)
        withStore(file) { store -> store.edit { it[floatPreferencesKey("light_brightness")] = 3.5f } }
        assertEquals(1.0f, withRepository(file) { it.settings.first() }.lightBrightness)
    }

    @Test
    fun anUnknownPageFlipModeIsVertical() {
        val file = File(tmp.root, "settings.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("page_flip_mode")] = "SCROLL3D" } }
        assertEquals(PageFlipMode.VERTICAL, withRepository(file) { it.settings.first() }.pageFlipMode)
    }

    @Test
    fun anyFontIdIsKeptAsIs() { // resolution, not storage, falls back to Literata
        val file = File(tmp.root, "settings.preferences_pb")
        withRepository(file) { repo -> repo.update { it.copy(fontId = "builtin:gone_in_v2") } }
        assertEquals("builtin:gone_in_v2", withRepository(file) { it.settings.first() }.fontId)
    }

    @Test
    fun voiceCastDefaultsAreSingleVoiceAndSpokenCues() { // spec v3 §4: fresh installs start on Sona
        val s = withRepository(File(tmp.root, "fresh.preferences_pb")) { it.settings.first() }
        assertEquals(VoiceCastMode.SINGLE_VOICE, s.defaultVoiceCastMode)
        assertFalse(s.defaultSkipDramaSpeakerCues)
    }

    @Test
    fun voiceCastDefaultsSurviveANewStore() {
        val file = File(tmp.root, "cast.preferences_pb")
        withRepository(file) { repo ->
            repo.update { it.copy(defaultVoiceCastMode = VoiceCastMode.SINGLE_VOICE, defaultSkipDramaSpeakerCues = true) }
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(VoiceCastMode.SINGLE_VOICE, s.defaultVoiceCastMode)
        assertTrue(s.defaultSkipDramaSpeakerCues)
    }

    @Test
    fun aMultiVoiceDefaultStoredAfterTheMigrationIsKept() { // once migrated, a stored Persona is the user's own choice
        val file = File(tmp.root, "persona.preferences_pb")
        withStore(file) { store ->
            store.edit {
                it[stringPreferencesKey("default_voice_cast_mode")] = "MULTI_VOICE"
                it[flag] = true
            }
        }
        assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        withMigratedRepository(file) { repo -> repo.update { it.copy(speed = 1.2f) } } // an unrelated change rewrites every key
        assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
    }

    @Test
    fun inheritOrAnUnknownStoredModeReadsAsTheSingleVoiceDefault() {
        val file = File(tmp.root, "odd.preferences_pb")
        withStore(file) { store -> store.edit { it[stringPreferencesKey("default_voice_cast_mode")] = "INHERIT" } }
        assertEquals(VoiceCastMode.SINGLE_VOICE, withRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        withStore(file) { store -> store.edit { it[stringPreferencesKey("default_voice_cast_mode")] = "CHORUS" } }
        assertEquals(VoiceCastMode.SINGLE_VOICE, withRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        withRepository(file) { repo -> repo.update { it.copy(defaultVoiceCastMode = VoiceCastMode.INHERIT) } }
        assertEquals(VoiceCastMode.SINGLE_VOICE, withRepository(file) { it.settings.first() }.defaultVoiceCastMode)
    }

    // ---- spec v3 §5.2: prosody preset ----

    @Test
    fun prosodyPresetDefaultsToCalm() { // also what an install from before the key reads
        val s = withRepository(File(tmp.root, "fresh.preferences_pb")) { it.settings.first() }
        assertEquals(ProsodyPreset.CALM, s.prosodyPreset)
    }

    @Test
    fun everyProsodyPresetSurvivesANewStore() {
        val file = File(tmp.root, "prosody.preferences_pb")
        for (preset in listOf(ProsodyPreset.NATURAL, ProsodyPreset.BRISK, ProsodyPreset.CALM)) {
            withRepository(file) { it.setProsodyPreset(preset) }
            assertEquals(preset, withRepository(file) { it.settings.first() }.prosodyPreset)
        }
    }

    @Test
    fun prosodyPresetIsStoredByNameUnderItsKey() {
        val file = File(tmp.root, "prosody.preferences_pb")
        withRepository(file) { it.setProsodyPreset(ProsodyPreset.BRISK) }
        assertEquals("BRISK", withStore(file) { store -> store.data.first()[stringPreferencesKey("prosody_preset")] })
    }

    @Test
    fun anUnknownOrCorruptProsodyPresetReadsAsCalm() {
        val file = File(tmp.root, "prosody.preferences_pb")
        for (stored in listOf("TURBO", "", "calm")) {
            withStore(file) { store -> store.edit { it[stringPreferencesKey("prosody_preset")] = stored } }
            assertEquals(stored, ProsodyPreset.CALM, withRepository(file) { it.settings.first() }.prosodyPreset)
        }
    }

    @Test
    fun settingThePresetKeepsPauseScaleAndCastDefault() {
        val file = File(tmp.root, "prosody.preferences_pb")
        withRepository(file) { repo ->
            repo.update { it.copy(pauseScale = 1.5f, defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE) }
            repo.setProsodyPreset(ProsodyPreset.NATURAL)
        }
        val s = withRepository(file) { it.settings.first() }
        assertEquals(1.5f, s.pauseScale)
        assertEquals(VoiceCastMode.MULTI_VOICE, s.defaultVoiceCastMode)
        assertEquals(ProsodyPreset.NATURAL, s.prosodyPreset)
    }

    // ---- A4: the one-time Sona default migration (sona_default_migrated_v1) ----

    private val flag = booleanPreferencesKey("sona_default_migrated_v1")
    private val castDefault = stringPreferencesKey("default_voice_cast_mode")

    private fun raw(file: File): Preferences = withStore(file) { it.data.first() }

    private fun legacyStore(file: File, mode: String) =
        withStore(file) { store -> store.edit { it[castDefault] = mode; it[floatPreferencesKey("speed")] = 1.1f } }

    @Test
    fun aLegacyMultiVoiceDefaultIsMigratedOnceToSona() {
        val file = File(tmp.root, "legacy-multi.preferences_pb")
        legacyStore(file, "MULTI_VOICE") // v1.5–v1.6.2: update() wrote the old default with every unrelated change
        assertEquals(VoiceCastMode.SINGLE_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        assertEquals("SINGLE_VOICE", raw(file)[castDefault])
        assertEquals(true, raw(file)[flag])
        assertEquals(1.1f, withMigratedRepository(file) { it.settings.first() }.speed) // nothing else is touched
    }

    @Test
    fun aLegacySingleVoiceDefaultStaysSona() {
        val file = File(tmp.root, "legacy-single.preferences_pb")
        legacyStore(file, "SINGLE_VOICE")
        assertEquals(VoiceCastMode.SINGLE_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        assertEquals(true, raw(file)[flag])
    }

    @Test
    fun aFreshInstallStartsOnSonaWithTheFlagSet() {
        val file = File(tmp.root, "fresh-migrated.preferences_pb")
        assertEquals(VoiceCastMode.SINGLE_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        assertEquals(true, raw(file)[flag])
    }

    @Test
    fun personaChosenAfterTheMigrationSurvivesRestartsAndUpdates() {
        val file = File(tmp.root, "chosen.preferences_pb")
        legacyStore(file, "MULTI_VOICE")
        withMigratedRepository(file) { repo -> repo.update { it.copy(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE) } }
        repeat(3) { i -> // restarts, each with an unrelated change that rewrites every key
            withMigratedRepository(file) { repo -> repo.update { it.copy(speed = 1.0f + i / 10f) } }
            assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
        }
        assertEquals(true, raw(file)[flag])
    }

    @Test
    fun theMigrationRunsOnceAndUpdatesKeepTheFlag() {
        val file = File(tmp.root, "once.preferences_pb")
        legacyStore(file, "MULTI_VOICE")
        withMigratedRepository(file) { it.settings.first() }
        withMigratedRepository(file) { repo -> repo.update { it.copy(pauseScale = 1.5f) } }
        assertEquals(true, raw(file)[flag])
        // A Persona written behind the repository's back (as a restore would) is not migrated again.
        withStore(file) { store -> store.edit { it[castDefault] = "MULTI_VOICE" } }
        assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(file) { it.settings.first() }.defaultVoiceCastMode)
    }

    /** A restored Persona default is the user's own earlier choice: the restore marks the flag, so it is never undone. */
    @Test
    fun anExplicitPersonaRestoreSetsTheFlagAndSurvivesRestarts() {
        val restore = BackupPreferences(defaultVoiceCastMode = "MULTI_VOICE")
        val migrated = File(tmp.root, "restore-migrated.preferences_pb")
        legacyStore(migrated, "MULTI_VOICE")
        assertEquals(VoiceCastMode.SINGLE_VOICE, withMigratedRepository(migrated) { it.settings.first() }.defaultVoiceCastMode)
        withMigratedRepository(migrated) { repo -> repo.update { PreferencesBackup.applyPreferences(it, restore) } }
        repeat(2) { assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(migrated) { it.settings.first() }.defaultVoiceCastMode) }
        assertEquals(true, raw(migrated)[flag])
        // Even a store the migration never saw (no flag at all) comes out of a restore with the flag set.
        val unmigrated = File(tmp.root, "restore-unmigrated.preferences_pb")
        legacyStore(unmigrated, "SINGLE_VOICE")
        withRepository(unmigrated) { repo -> repo.update { PreferencesBackup.applyPreferences(it, restore) } }
        assertEquals(true, raw(unmigrated)[flag])
        assertEquals(VoiceCastMode.MULTI_VOICE, withMigratedRepository(unmigrated) { it.settings.first() }.defaultVoiceCastMode)
    }

    // ---- v1.7.1: the retired engine choices never strand anyone ----

    private val engineKey = stringPreferencesKey("engine")
    private val autoEcoKey = booleanPreferencesKey("auto_eco")
    private val governorKey = stringPreferencesKey("governor_mode")

    /** What a v1.7.0 user who chose Power Saver, turned Auto-Eco off and saved battery left behind. */
    private fun v170PowerSaverStore(file: File) = withStore(file) { store ->
        store.edit {
            it[engineKey] = "ECO"
            it[autoEcoKey] = false
            it[governorKey] = "ADAPTIVE"
            it[floatPreferencesKey("speed")] = 1.2f
        }
    }

    private fun assertAutomatic(s: Settings) {
        assertEquals(EngineKind.QUALITY, s.engine)
        assertTrue(s.autoEco)
        assertEquals(GovernorMode.PREFER_QUALITY, s.governorMode)
    }

    @Test
    fun aV170PowerSaverStoreReadsAsTheAutomaticSafetyNetAndKeepsEverythingElse() {
        val file = File(tmp.root, "v170.preferences_pb")
        v170PowerSaverStore(file)
        repeat(2) { // idempotent: every read normalizes, nothing has to run once
            val s = withMigratedRepository(file) { it.settings.first() }
            assertAutomatic(s)
            assertEquals(1.2f, s.speed)
        }
        assertEquals("a read writes nothing", "ECO", raw(file)[engineKey])
        withMigratedRepository(file) { repo -> repo.update { it.copy(pauseScale = 1.25f) } } // any later write
        assertEquals("QUALITY", raw(file)[engineKey])
        assertEquals(true, raw(file)[autoEcoKey])
        assertEquals("PREFER_QUALITY", raw(file)[governorKey])
        assertEquals(true, raw(file)[flag]) // the Sona migration flag is untouched by this
    }

    @Test
    fun unknownStoredEngineValuesStillRead() {
        val file = File(tmp.root, "odd.preferences_pb")
        withStore(file) { store -> store.edit { it[engineKey] = "TURBO"; it[governorKey] = "" } }
        assertAutomatic(withRepository(file) { it.settings.first() })
    }

    @Test
    fun aRestoredOlderBackupWithPowerSaverDoesNotStrandTheUser() {
        val file = File(tmp.root, "restore-eco.preferences_pb")
        val old = BackupPreferences(engine = "ECO", autoEco = false, saveBatteryByLoweringQuality = true, speechRate = 1.3)
        withMigratedRepository(file) { repo -> repo.update { PreferencesBackup.applyPreferences(it, old) } }
        val s = withMigratedRepository(file) { it.settings.first() }
        assertAutomatic(s)
        assertEquals(1.3f, s.speed) // the rest of the backup still applies
        assertEquals("QUALITY", raw(file)[engineKey])
        // And an export afterwards carries the normalized values, so the next restore is clean too.
        val exported = PreferencesBackup.toBackup(s)
        assertEquals("QUALITY", exported.engine)
        assertEquals(true, exported.autoEco)
        assertEquals(false, exported.saveBatteryByLoweringQuality)
    }

    @Test
    fun restoredBackupsWithEveryOldEngineAndPolicyNameRestoreCleanly() {
        for ((engine, saveBattery) in listOf("ECO" to true, "QUALITY" to false, "ECO" to false, "QUALITY" to true, null to null)) {
            val file = File(tmp.root, "restore-$engine-$saveBattery.preferences_pb")
            val p = BackupPreferences(engine = engine, saveBatteryByLoweringQuality = saveBattery)
            withMigratedRepository(file) { repo -> repo.update { PreferencesBackup.applyPreferences(it, p) } }
            assertAutomatic(withMigratedRepository(file) { it.settings.first() })
        }
    }

    @Test
    fun theSafetyNetNormalizationIsIdempotent() {
        val legacy = Settings(engine = EngineKind.ECO, autoEco = false, governorMode = GovernorMode.ADAPTIVE, speed = 1.4f)
        val once = legacy.withAutomaticSafetyNet()
        assertEquals(once, once.withAutomaticSafetyNet())
        assertAutomatic(once)
        assertEquals(1.4f, once.speed)
    }

    @Test
    fun theMigrationReadsTheFlagAloneAndWritesBothKeys() = runBlocking {
        val legacy = preferencesOf(castDefault to "MULTI_VOICE")
        assertTrue(SonaDefaultMigration.shouldMigrate(legacy))
        val migrated = SonaDefaultMigration.migrate(legacy)
        assertEquals("SINGLE_VOICE", migrated[castDefault])
        assertEquals(true, migrated[flag])
        assertFalse(SonaDefaultMigration.shouldMigrate(migrated))
        assertFalse(SonaDefaultMigration.shouldMigrate(preferencesOf(flag to true, castDefault to "MULTI_VOICE")))
    }
}
