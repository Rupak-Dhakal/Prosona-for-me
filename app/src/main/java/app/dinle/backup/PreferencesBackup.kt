package app.dinle.backup

import app.dinle.core.backup.BackupPreferences
import app.dinle.core.backup.BackupReaderPreferences
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.data.AccentPalette
import app.dinle.data.AppTheme
import app.dinle.data.GovernorMode
import app.dinle.data.LibraryViewMode
import app.dinle.data.PageFlipMode
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import app.dinle.domain.stats.StreakCalculator
import app.dinle.fonts.CustomFont
import app.dinle.fonts.FontCatalog
import app.dinle.ui.reader.ReaderBrightness

/**
 * Settings ↔ the backup's device-independent preferences (plan §2). Model ids and the app language stay on the phone:
 * voices are not in a backup, and the language belongs to the device. Restoring is forgiving: an unknown enum name or
 * an out-of-range number leaves that setting as it is instead of failing the restore. The exceptions are the app
 * theme (v1.5.2 §2.6): an unknown name there resets it to SYSTEM, see [restoredAppTheme]; and the accent (v1.6.1),
 * which a missing or unknown name resets to TERRACOTTA, see [restoredAccentPalette].
 *
 * A4 adds the Rhythm preset and the default narration (Sona / Persona) under the forgiving rule: a missing or unknown
 * name keeps this phone's value. A restored narration default is written by SettingsRepository.update, which also marks
 * the one-time Sona migration done, so the restored choice is never migrated away.
 */
object PreferencesBackup {
    // The ranges the app itself enforces: SettingsViewModel's setters and PlaybackEngine.setSpeed.
    val FONT_SCALE_RANGE: ClosedFloatingPointRange<Double> = 0.7..2.0
    val LINE_HEIGHT_RANGE: ClosedFloatingPointRange<Double> = 1.0..2.2
    val PAUSE_SCALE_RANGE: ClosedFloatingPointRange<Double> = 0.5..2.0
    val SPEECH_RATE_RANGE: ClosedFloatingPointRange<Double> = 0.5..2.0

    const val QUALITY: String = "QUALITY"
    const val ECO: String = "ECO"

    fun toBackup(s: Settings): BackupPreferences = BackupPreferences(
        readerTheme = s.readerTheme.name,
        fontScale = s.fontScale.toDouble(),
        lineHeight = s.lineHeight.toDouble(),
        speechRate = s.speed.toDouble(),
        pauseScale = s.pauseScale.toDouble(),
        followAudio = s.followAudio,
        autoEco = s.autoEco,
        saveBatteryByLoweringQuality = s.governorMode == GovernorMode.ADAPTIVE,
        dailyGoalMinutes = s.dailyGoalMinutes,
        libraryViewMode = s.libraryViewMode.name,
        engine = s.engine.name,
        voices = mapOf(
            QUALITY to s.qualityVoiceIds.mapKeys { it.key.tag },
            ECO to s.ecoVoiceIds.mapKeys { it.key.tag },
        ),
        appTheme = s.appTheme.name,
        accentPalette = s.accentPalette.name,
        prosodyPreset = s.prosodyPreset.name,
        defaultVoiceCastMode = s.defaultVoiceCastMode.name,
    )

    fun applyPreferences(settings: Settings, p: BackupPreferences): Settings {
        var s = settings
        p.readerTheme?.let { name -> ReaderTheme.entries.firstOrNull { it.name == name } }?.let { s = s.copy(readerTheme = it) }
        p.fontScale.inRange(FONT_SCALE_RANGE)?.let { s = s.copy(fontScale = it) }
        p.lineHeight.inRange(LINE_HEIGHT_RANGE)?.let { s = s.copy(lineHeight = it) }
        p.speechRate.inRange(SPEECH_RATE_RANGE)?.let { s = s.copy(speed = it) }
        p.pauseScale.inRange(PAUSE_SCALE_RANGE)?.let { s = s.copy(pauseScale = it) }
        p.followAudio?.let { s = s.copy(followAudio = it) }
        p.autoEco?.let { s = s.copy(autoEco = it) }
        p.saveBatteryByLoweringQuality?.let {
            s = s.copy(governorMode = if (it) GovernorMode.ADAPTIVE else GovernorMode.PREFER_QUALITY)
        }
        p.dailyGoalMinutes?.let { s = s.copy(dailyGoalMinutes = StreakCalculator.clampGoal(it)) }
        p.libraryViewMode?.let { name -> LibraryViewMode.entries.firstOrNull { it.name == name } }?.let { s = s.copy(libraryViewMode = it) }
        p.engine?.let { name -> EngineKind.entries.firstOrNull { it.name == name } }?.let { s = s.copy(engine = it) }
        p.appTheme?.let { s = s.copy(appTheme = restoredAppTheme(it)) }
        s = s.copy(accentPalette = restoredAccentPalette(p.accentPalette))
        p.prosodyPreset?.let { name -> ProsodyPreset.entries.firstOrNull { it.name == name } }?.let { s = s.copy(prosodyPreset = it) }
        // INHERIT is a per-book choice, never a global default (SettingsViewModel refuses it too).
        p.defaultVoiceCastMode
            ?.let { name -> VoiceCastMode.entries.firstOrNull { it.name == name && it != VoiceCastMode.INHERIT } }
            ?.let { s = s.copy(defaultVoiceCastMode = it) }
        s = s.copy(
            qualityVoiceIds = s.qualityVoiceIds + voicesFor(p.voices[QUALITY]),
            ecoVoiceIds = s.ecoVoiceIds + voicesFor(p.voices[ECO]),
        )
        return s
    }

    /**
     * v1.5.2 §2.6. A file from before v1.5.2 has no appTheme and [applyPreferences] leaves the current one alone; a
     * name this build does not know (a later version's theme) becomes SYSTEM, the theme every phone can show.
     */
    fun restoredAppTheme(name: String): AppTheme = AppTheme.entries.firstOrNull { it.name == name } ?: AppTheme.SYSTEM

    /**
     * v1.6.1. Every build that wrote a backup without the key (v1.3–v1.6.0) had only the terracotta accent, so a
     * missing name restores the look the backup was made with, TERRACOTTA, rather than keeping this phone's. A name
     * this build does not know (a later version's accent) becomes TERRACOTTA too.
     */
    fun restoredAccentPalette(name: String?): AccentPalette =
        AccentPalette.entries.firstOrNull { it.name == name } ?: AccentPalette.TERRACOTTA

    /** v1.4 spec §6: the reader settings that travel. The strip's expanded state is a layout detail and stays here. */
    fun toReaderBackup(s: Settings): BackupReaderPreferences = BackupReaderPreferences(
        pageFlipMode = s.pageFlipMode.name,
        fontId = s.fontId,
        brightnessAuto = s.brightnessAuto,
        lightBrightness = s.lightBrightness.toDouble(),
        darkBrightness = s.darkBrightness.toDouble(),
    )

    /**
     * v1.4 spec §7.2, as forgiving as [applyPreferences]: an unknown page-flip mode or a brightness outside
     * 0.01..1.0 leaves that setting alone. [customFontShas] are the custom fonts usable on this device after the
     * restore's own fonts were adopted; the font id is resolved against them by [restoredFontId].
     */
    fun applyReaderPreferences(settings: Settings, p: BackupReaderPreferences, customFontShas: Set<String>): Settings {
        var s = settings
        p.pageFlipMode?.let { name -> PageFlipMode.entries.firstOrNull { it.name == name } }?.let { s = s.copy(pageFlipMode = it) }
        p.fontId?.let { s = s.copy(fontId = restoredFontId(it, customFontShas)) }
        p.brightnessAuto?.let { s = s.copy(brightnessAuto = it) }
        p.lightBrightness.brightness()?.let { s = s.copy(lightBrightness = it) }
        p.darkBrightness.brightness()?.let { s = s.copy(darkBrightness = it) }
        return s
    }

    /**
     * Edge case 5: a font id this device cannot draw becomes Literata, silently. That is an unknown built-in, or a
     * custom font whose file did not come along (a .prosona.json never carries fonts) and is not imported here either.
     * Unlike other fields an unusable id is replaced rather than ignored: the backup did ask for a different font.
     */
    fun restoredFontId(fontId: String, customFontShas: Set<String>): String {
        if (fontId.startsWith(FontCatalog.BUILTIN_PREFIX) && FontCatalog.builtIn(fontId) != null) return fontId
        val sha = CustomFont.shaOf(fontId)
        if (sha != null && sha in customFontShas) return fontId
        return FontCatalog.DEFAULT_ID
    }

    /**
     * Compared as a Float, the type Settings keeps: an exported 0.01f reads back as 0.009999999776…, just under the
     * floor as a Double, and must still restore as the floor.
     */
    private fun Double?.brightness(): Float? =
        this?.toFloat()?.takeIf { it.isFinite() && it >= ReaderBrightness.MIN && it <= ReaderBrightness.MAX }

    /** Known language tags only; a negative speaker id is not a speaker. */
    private fun voicesFor(byTag: Map<String, Int>?): Map<BookLanguage, Int> = byTag.orEmpty().mapNotNull { (tag, id) ->
        val language = BookLanguage.entries.firstOrNull { it.tag == tag } ?: return@mapNotNull null
        if (id < 0) null else language to id
    }.toMap()

    private fun Double?.inRange(range: ClosedFloatingPointRange<Double>): Float? =
        this?.takeIf { !it.isNaN() && it in range }?.toFloat()
}
