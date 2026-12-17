package app.dinle.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.domain.stats.StreakCalculator
import app.dinle.fonts.FontCatalog
import app.dinle.ui.reader.ReaderBrightness
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Governor v2 §2.6. PREFER_QUALITY: voice quality is only lowered when the phone overheats or cannot keep up. ADAPTIVE
 * also traded quality for battery and warmth. v1.7.1 retired the Settings switch: both names still read (old DataStore
 * values and backups), and [withAutomaticSafetyNet] turns every stored value into PREFER_QUALITY.
 */
enum class GovernorMode { PREFER_QUALITY, ADAPTIVE }

/** UI polish v1 §12.1: the reader's palette. AUTO follows the resolved app theme (v1.5.2 §2.4). */
enum class ReaderTheme { AUTO, PAPER, SEPIA, NIGHT, BLACK }

/**
 * v1.5.2 §2.1: the app chrome's palette. SYSTEM (the default, also for installs from before the key existed) follows
 * the phone's light or dark setting; AMOLED is the pure-black variant of Night.
 */
enum class AppTheme { SYSTEM, PAPER, NIGHT, AMOLED }

/**
 * v1.6.1: the accent on interactive UI (buttons, chips, sliders, rings), chosen apart from the surface theme and shown
 * in both its light and dark tone. TERRACOTTA (the default, also for installs from before the key existed) is the
 * exact pre-v1.6.1 look. Declaration order is the picker's order.
 */
enum class AccentPalette { TERRACOTTA, SLATE_BLUE, FOREST_GREEN, CLARET_RED, OCHRE_AMBER, MUTED_TEAL, DUSTY_PLUM, GRAPHITE_INK }

/** v1.1 §3.3: how the Library shows books. */
enum class LibraryViewMode { COVERS, SPINES }

/** v1.4 spec §3.1: VERTICAL is the v1.3 scrolling reader; HORIZONTAL shows the chapter as swiped pages. */
enum class PageFlipMode { VERTICAL, HORIZONTAL }

data class Settings(
    /**
     * The preferred engine. v1.7.1 retired the manual Standard | Power Saver choice: SettingsRepository reads and writes
     * QUALITY whatever is stored ([withAutomaticSafetyNet]), and the lighter voice is only ever a runtime fallback.
     */
    val engine: EngineKind = EngineKind.QUALITY,
    val qualityModelIds: Map<BookLanguage, String> = emptyMap(),
    val ecoModelIds: Map<BookLanguage, String> = emptyMap(),
    val qualityVoiceIds: Map<BookLanguage, Int> = emptyMap(),
    val ecoVoiceIds: Map<BookLanguage, Int> = emptyMap(),
    val speed: Float = 1.0f,
    val pauseScale: Float = 1.0f,
    val fontScale: Float = 1.0f,
    val lineHeight: Float = 1.5f,
    val followAudio: Boolean = true,
    /** v1.7.1: the automatic safety net is always on; kept for old backups, read and written as true. */
    val autoEco: Boolean = true,
    /** v1.7.1: kept for old backups, read and written as PREFER_QUALITY. */
    val governorMode: GovernorMode = GovernorMode.PREFER_QUALITY,
    val readerTheme: ReaderTheme = ReaderTheme.AUTO,
    val appTheme: AppTheme = AppTheme.SYSTEM,
    val accentPalette: AccentPalette = AccentPalette.TERRACOTTA,
    /** API < 33 only: the in-app language. On 33+ the framework's per-app locale is the source of truth. */
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    /** v1.1: minutes a day for the goal ring, always within 5..180 (StreakCalculator.clampGoal). */
    val dailyGoalMinutes: Int = StreakCalculator.DEFAULT_GOAL_MINUTES,
    val libraryViewMode: LibraryViewMode = LibraryViewMode.COVERS,
    /** v1.4 spec §6: reader preferences. */
    val pageFlipMode: PageFlipMode = PageFlipMode.VERTICAL,
    /** `builtin:<name>` or `custom:<sha256>`; any value is kept, resolution falls back to Literata. */
    val fontId: String = FontCatalog.DEFAULT_ID,
    /** True: the reader window follows the system brightness (BRIGHTNESS_OVERRIDE_NONE). */
    val brightnessAuto: Boolean = true,
    /** Paper and Sepia; always within ReaderBrightness.MIN..MAX. */
    val lightBrightness: Float = DEFAULT_LIGHT_BRIGHTNESS,
    /** Night and Black; always within ReaderBrightness.MIN..MAX. */
    val darkBrightness: Float = DEFAULT_DARK_BRIGHTNESS,
    val brightnessStripExpanded: Boolean = true,
    /**
     * v1.5.0 spec §3.2: how books on INHERIT read dialogue; MULTI_VOICE or SINGLE_VOICE, never INHERIT. Spec v3 §4: a
     * missing key reads SINGLE_VOICE (Sona); [SonaDefaultMigration] resets an older stored value once, and a
     * MULTI_VOICE (Persona) chosen after it is kept.
     */
    val defaultVoiceCastMode: VoiceCastMode = VoiceCastMode.SINGLE_VOICE,
    /** v1.5.0: books that inherit leave spoken character names in plays to the narrator (false) or skip them. */
    val defaultSkipDramaSpeakerCues: Boolean = false,
    /** Spec v3 §5.2: the narration tempo and pause style; a missing or unknown value reads CALM. */
    val prosodyPreset: ProsodyPreset = ProsodyPreset.DEFAULT,
) {
    fun modelIdFor(kind: EngineKind, language: BookLanguage): String? = when (kind) {
        EngineKind.QUALITY -> qualityModelIds[language]
        EngineKind.ECO -> ecoModelIds[language]
    }

    /** The speaker ("sid") chosen for [kind] and [language]; 0 until one is picked. */
    fun voiceFor(kind: EngineKind, language: BookLanguage): Int = when (kind) {
        EngineKind.QUALITY -> qualityVoiceIds[language]
        EngineKind.ECO -> ecoVoiceIds[language]
    } ?: 0

    /** Picks speaker [voiceId] for one engine and language only; the other language keeps its own. */
    fun withVoice(kind: EngineKind, language: BookLanguage, voiceId: Int): Settings = when (kind) {
        EngineKind.QUALITY -> copy(qualityVoiceIds = qualityVoiceIds + (language to voiceId))
        EngineKind.ECO -> copy(ecoVoiceIds = ecoVoiceIds + (language to voiceId))
    }

    /**
     * v1.7.1: the manual engine choice, the Auto-Eco switch and the Save-battery switch are gone from the UI, so no
     * stored value may keep a user on Power Saver, without the safety net or on the battery governor with no way back.
     * Applied on every read and every write, it covers a v1.7.0 DataStore, a restored older backup and any later write
     * alike, idempotently; a one-time flag could not, because every write (a restore included) would re-stamp it.
     */
    fun withAutomaticSafetyNet(): Settings =
        copy(engine = EngineKind.QUALITY, autoEco = true, governorMode = GovernorMode.PREFER_QUALITY)

    companion object {
        const val DEFAULT_LIGHT_BRIGHTNESS: Float = 0.6f
        const val DEFAULT_DARK_BRIGHTNESS: Float = 0.3f
    }
}

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    produceMigrations = { listOf(SonaDefaultMigration) },
)

class SettingsRepository(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.settingsStore)

    val settings: Flow<Settings> = store.data.map { it.toSettings() }

    suspend fun update(transform: (Settings) -> Settings) {
        store.edit { prefs -> prefs.write(transform(prefs.toSettings())) }
    }

    /** Spec v3 §5.2: playback picks it up through its settings collector, at the current sentence. */
    suspend fun setProsodyPreset(preset: ProsodyPreset) = update { it.copy(prosodyPreset = preset) }
}

/**
 * A4: v1.5–v1.6.2 rewrote every key on any change, so a stored MULTI_VOICE default may never have been chosen. Once,
 * before the first read, the global default becomes SINGLE_VOICE (Sona) and [FLAG_KEY] is set; from then on a stored
 * MULTI_VOICE (Persona) is the user's choice and is kept. Books' own modes are in Room and are never touched here.
 */
object SonaDefaultMigration : DataMigration<Preferences> {
    const val FLAG_KEY: String = "sona_default_migrated_v1"

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[Keys.sonaDefaultMigrated] != true

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        this[Keys.defaultVoiceCastMode] = VoiceCastMode.SINGLE_VOICE.name
        this[Keys.sonaDefaultMigrated] = true
    }.toPreferences()

    override suspend fun cleanUp() = Unit
}

// Keys are per language so EN and TR books can each keep their own model and voice.
private object Keys {
    val engine = stringPreferencesKey("engine")
    val speed = floatPreferencesKey("speed")
    val pauseScale = floatPreferencesKey("pause_scale")
    val fontScale = floatPreferencesKey("font_scale")
    val lineHeight = floatPreferencesKey("line_height")
    val followAudio = booleanPreferencesKey("follow_audio")
    val autoEco = booleanPreferencesKey("auto_eco")
    val governorMode = stringPreferencesKey("governor_mode")
    val readerTheme = stringPreferencesKey("reader_theme")
    val appTheme = stringPreferencesKey("app_theme")
    val accentPalette = stringPreferencesKey("accent_palette")
    val appLanguage = stringPreferencesKey("app_language")
    val dailyGoalMinutes = intPreferencesKey("daily_goal_minutes")
    val libraryViewMode = stringPreferencesKey("library_view_mode")
    val pageFlipMode = stringPreferencesKey("page_flip_mode")
    val fontId = stringPreferencesKey("font_id")
    val brightnessAuto = booleanPreferencesKey("brightness_auto")
    val lightBrightness = floatPreferencesKey("light_brightness")
    val darkBrightness = floatPreferencesKey("dark_brightness")
    val brightnessStripExpanded = booleanPreferencesKey("brightness_strip_expanded")
    val defaultVoiceCastMode = stringPreferencesKey("default_voice_cast_mode")
    val defaultSkipDramaSpeakerCues = booleanPreferencesKey("default_skip_drama_speaker_cues")
    val prosodyPreset = stringPreferencesKey("prosody_preset")
    val sonaDefaultMigrated = booleanPreferencesKey(SonaDefaultMigration.FLAG_KEY)
    fun qualityModel(l: BookLanguage) = stringPreferencesKey("quality_model_${l.tag}")
    fun ecoModel(l: BookLanguage) = stringPreferencesKey("eco_model_${l.tag}")
    fun qualityVoice(l: BookLanguage) = intPreferencesKey("quality_voice_${l.tag}")
    fun ecoVoice(l: BookLanguage) = intPreferencesKey("eco_voice_${l.tag}")
}

private fun <T> Preferences.perLanguage(key: (BookLanguage) -> Preferences.Key<T>): Map<BookLanguage, T> =
    BookLanguage.entries.mapNotNull { l -> this[key(l)]?.let { l to it } }.toMap()

private fun <T> MutablePreferences.writePerLanguage(key: (BookLanguage) -> Preferences.Key<T>, values: Map<BookLanguage, T>) {
    BookLanguage.entries.forEach { l -> values[l]?.let { this[key(l)] = it } ?: remove(key(l)) }
}

private fun Preferences.toSettings(): Settings {
    val d = Settings()
    // Old values still parse (unknown ones fall back), then the retired choices are normalized.
    return Settings(
        engine = EngineKind.entries.firstOrNull { it.name == this[Keys.engine] } ?: d.engine,
        qualityModelIds = perLanguage(Keys::qualityModel),
        ecoModelIds = perLanguage(Keys::ecoModel),
        qualityVoiceIds = perLanguage(Keys::qualityVoice),
        ecoVoiceIds = perLanguage(Keys::ecoVoice),
        speed = this[Keys.speed] ?: d.speed,
        pauseScale = this[Keys.pauseScale] ?: d.pauseScale,
        fontScale = this[Keys.fontScale] ?: d.fontScale,
        lineHeight = this[Keys.lineHeight] ?: d.lineHeight,
        followAudio = this[Keys.followAudio] ?: d.followAudio,
        autoEco = this[Keys.autoEco] ?: d.autoEco,
        // A missing or unknown value reads as the default: no migration for existing installs.
        governorMode = GovernorMode.entries.firstOrNull { it.name == this[Keys.governorMode] } ?: d.governorMode,
        readerTheme = this[Keys.readerTheme]?.let { runCatching { ReaderTheme.valueOf(it) }.getOrNull() } ?: d.readerTheme,
        appTheme = AppTheme.entries.firstOrNull { it.name == this[Keys.appTheme] } ?: d.appTheme,
        accentPalette = AccentPalette.entries.firstOrNull { it.name == this[Keys.accentPalette] } ?: d.accentPalette,
        appLanguage = AppLanguage.entries.firstOrNull { it.name == this[Keys.appLanguage] } ?: d.appLanguage,
        dailyGoalMinutes = StreakCalculator.clampGoal(this[Keys.dailyGoalMinutes] ?: d.dailyGoalMinutes),
        libraryViewMode = LibraryViewMode.entries.firstOrNull { it.name == this[Keys.libraryViewMode] } ?: d.libraryViewMode,
        pageFlipMode = PageFlipMode.entries.firstOrNull { it.name == this[Keys.pageFlipMode] } ?: d.pageFlipMode,
        fontId = this[Keys.fontId] ?: d.fontId,
        brightnessAuto = this[Keys.brightnessAuto] ?: d.brightnessAuto,
        // Clamped on read too: a value written by an older build or a bad restore must never darken the panel to 0.
        lightBrightness = ReaderBrightness.clamp(this[Keys.lightBrightness] ?: d.lightBrightness, d.lightBrightness),
        darkBrightness = ReaderBrightness.clamp(this[Keys.darkBrightness] ?: d.darkBrightness, d.darkBrightness),
        brightnessStripExpanded = this[Keys.brightnessStripExpanded] ?: d.brightnessStripExpanded,
        defaultVoiceCastMode = VoiceCastMode.entries
            .firstOrNull { it.name == this[Keys.defaultVoiceCastMode] && it != VoiceCastMode.INHERIT } ?: d.defaultVoiceCastMode,
        defaultSkipDramaSpeakerCues = this[Keys.defaultSkipDramaSpeakerCues] ?: d.defaultSkipDramaSpeakerCues,
        prosodyPreset = ProsodyPreset.entries.firstOrNull { it.name == this[Keys.prosodyPreset] } ?: d.prosodyPreset,
    ).withAutomaticSafetyNet()
}

private fun MutablePreferences.write(settings: Settings) {
    val s = settings.withAutomaticSafetyNet()
    this[Keys.engine] = s.engine.name
    writePerLanguage(Keys::qualityModel, s.qualityModelIds)
    writePerLanguage(Keys::ecoModel, s.ecoModelIds)
    writePerLanguage(Keys::qualityVoice, s.qualityVoiceIds)
    writePerLanguage(Keys::ecoVoice, s.ecoVoiceIds)
    this[Keys.speed] = s.speed
    this[Keys.pauseScale] = s.pauseScale
    this[Keys.fontScale] = s.fontScale
    this[Keys.lineHeight] = s.lineHeight
    this[Keys.followAudio] = s.followAudio
    this[Keys.autoEco] = s.autoEco
    this[Keys.governorMode] = s.governorMode.name
    this[Keys.readerTheme] = s.readerTheme.name
    this[Keys.appTheme] = s.appTheme.name
    this[Keys.accentPalette] = s.accentPalette.name
    this[Keys.appLanguage] = s.appLanguage.name
    this[Keys.dailyGoalMinutes] = StreakCalculator.clampGoal(s.dailyGoalMinutes)
    this[Keys.libraryViewMode] = s.libraryViewMode.name
    this[Keys.pageFlipMode] = s.pageFlipMode.name
    this[Keys.fontId] = s.fontId
    this[Keys.brightnessAuto] = s.brightnessAuto
    this[Keys.lightBrightness] = ReaderBrightness.clamp(s.lightBrightness, Settings.DEFAULT_LIGHT_BRIGHTNESS)
    this[Keys.darkBrightness] = ReaderBrightness.clamp(s.darkBrightness, Settings.DEFAULT_DARK_BRIGHTNESS)
    this[Keys.brightnessStripExpanded] = s.brightnessStripExpanded
    // INHERIT is a per-book value only; the global default is always a real mode.
    this[Keys.defaultVoiceCastMode] =
        (s.defaultVoiceCastMode.takeIf { it != VoiceCastMode.INHERIT } ?: Settings().defaultVoiceCastMode).name
    this[Keys.defaultSkipDramaSpeakerCues] = s.defaultSkipDramaSpeakerCues
    this[Keys.prosodyPreset] = s.prosodyPreset.name
    // Every write follows the migration (DataStore runs it before any read or write), so the default written here,
    // a restored one included, is never reset by it.
    this[Keys.sonaDefaultMigrated] = true
}
