package app.dinle.ui.settings

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.Book
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.data.AccentPalette
import app.dinle.data.AppLanguage
import app.dinle.data.AppTheme
import app.dinle.data.InstalledModel
import app.dinle.data.ModelRepository
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import app.dinle.data.SettingsRepository
import app.dinle.locale.AppLocaleController
import app.dinle.playback.ProfileResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One engine × language slot: the installed models that can fill it and the one in use (ProfileResolver's rule). */
data class VoiceSlot(
    val kind: EngineKind,
    val language: BookLanguage,
    val candidates: List<InstalledModel>,
    val model: InstalledModel?,
    val voiceId: Int,
)

/** What an empty slot says: a voice can be added, or (Croatian) no lighter voice exists and the main one reads alone. */
@StringRes
internal fun VoiceSlot.missingVoiceRes(): Int =
    if (kind == EngineKind.ECO && !LanguageProfile.of(language).hasPiperVoices) R.string.settings_no_lighter_voice else R.string.settings_no_voice

/**
 * The languages Settings lists voices for: those with a book in the library or a voice pack of their own. A pack that
 * reads many languages (Supertonic) does not count as each one's: it would bring back a row for every language there is.
 */
internal fun voiceLanguages(installed: List<InstalledModel>, inLibrary: Set<BookLanguage>): List<BookLanguage> {
    val withOwnPack = installed.mapNotNull { it.languages.singleOrNull() }
    return BookLanguage.entries.filter { it in inLibrary || it in withOwnPack }
}

data class SettingsUiState(
    val settings: Settings = Settings(),
    /** Both engines for each of [voiceLanguages]. */
    val slots: List<VoiceSlot> = emptyList(),
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
)

/**
 * Settings screen (Phase 5; v1.7.1's four groups). Writes go straight to DataStore; playback reads them at the next
 * play or restart. There is no engine, Auto-Eco or Save-battery setter any more: the main voice is always preferred and
 * the lighter one is an automatic safety net (SettingsRepository.withAutomaticSafetyNet).
 */
class SettingsViewModel(
    private val repository: SettingsRepository,
    models: ModelRepository,
    books: Flow<List<Book>>,
    private val onVoiceChanged: () -> Unit = {},
    private val locale: AppLocaleController? = null,
    private val onCastDefaultsChanged: () -> Unit = {},
    /** PlaybackEngine.setSpeed: an engaged book hears a new default speed from the current sentence. */
    private val onSpeedChanged: (Float) -> Unit = {},
) : ViewModel() {
    // Read once per ViewModel: a language change recreates the Activity, and the screen re-reads it then.
    private val appLanguage = MutableStateFlow(locale?.current() ?: AppLanguage.SYSTEM)

    // The books table changes with every saved position; only its languages matter here.
    private val libraryLanguages: Flow<Set<BookLanguage>> =
        books.map { library -> library.mapTo(HashSet()) { it.language } }.distinctUntilChanged()

    val state: StateFlow<SettingsUiState> =
        combine(repository.settings, models.observeModels(), libraryLanguages, appLanguage) { s, installed, inLibrary, language ->
            SettingsUiState(s, slots(s, installed, voiceLanguages(installed, inLibrary)), language)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState(appLanguage = appLanguage.value))

    /**
     * Applies the UI language. Returns true when the caller must recreate the Activity (API < 33); on 33+ the
     * framework does it. Playback lives in the service and the app container, so neither path interrupts it.
     */
    fun setAppLanguage(language: AppLanguage): Boolean {
        val controller = locale ?: return false
        val recreate = controller.apply(language)
        appLanguage.value = controller.current()
        // Below 33 DataStore keeps the choice too; the ViewModel outlives the recreate, so the write still lands.
        if (controller.isLegacy) update { it.copy(appLanguage = language) }
        return recreate
    }

    fun setModel(slot: VoiceSlot, model: InstalledModel) = update {
        // A different model has its own voice numbering: start again at voice 0.
        when (slot.kind) {
            EngineKind.QUALITY -> it.copy(
                qualityModelIds = it.qualityModelIds + (slot.language to model.id),
                qualityVoiceIds = it.qualityVoiceIds - slot.language,
            )
            EngineKind.ECO -> it.copy(
                ecoModelIds = it.ecoModelIds + (slot.language to model.id),
                ecoVoiceIds = it.ecoVoiceIds - slot.language,
            )
        }
    }

    fun setVoice(slot: VoiceSlot, voiceId: Int) {
        val count = slot.model?.voiceCount ?: return
        val voice = voiceId.coerceIn(0, (count - 1).coerceAtLeast(0))
        viewModelScope.launch {
            repository.update { it.withVoice(slot.kind, slot.language, voice) }
            // After the write: a book playing in this engine and language switches at the current sentence.
            onVoiceChanged()
        }
    }

    fun setPauseScale(scale: Float) = update { it.copy(pauseScale = scale.coerceIn(0.5f, 2.0f)) }

    /** A4 Rhythm: the default preset; a playing book hears it from the current sentence (AppContainer → setProsody). */
    fun setProsodyPreset(preset: ProsodyPreset) = update { it.copy(prosodyPreset = preset) }

    /**
     * v1.7.1: the default speed, the same value the Listening sheet's slider saves. Called once per slider release, so
     * an engaged book restarts its sentence once, as from the sheet.
     */
    fun setSpeed(speed: Float) {
        val value = speed.coerceIn(0.5f, 2.0f)
        viewModelScope.launch {
            repository.update { it.copy(speed = value) }
            onSpeedChanged(value)
        }
    }

    /** v1.5.0: the voice mode of every book that has not picked its own; heard from the current sentence. */
    fun setDefaultVoiceCastMode(mode: VoiceCastMode) {
        if (mode == VoiceCastMode.INHERIT) return
        viewModelScope.launch {
            repository.update { it.copy(defaultVoiceCastMode = mode) }
            onCastDefaultsChanged()
        }
    }

    fun setDefaultSkipCues(on: Boolean) {
        viewModelScope.launch {
            repository.update { it.copy(defaultSkipDramaSpeakerCues = on) }
            onCastDefaultsChanged()
        }
    }

    fun setFollowAudio(on: Boolean) = update { it.copy(followAudio = on) }

    fun setFontScale(scale: Float) = update { it.copy(fontScale = scale.coerceIn(0.7f, 2.0f)) }

    fun setLineHeight(height: Float) = update { it.copy(lineHeight = height.coerceIn(1.0f, 2.2f)) }

    fun setReaderTheme(theme: ReaderTheme) = update { it.copy(readerTheme = theme) }

    /** v1.5.2 §2.5: the whole app (and AUTO reader books) re-themes as soon as DataStore emits. */
    fun setAppTheme(theme: AppTheme) = update { it.copy(appTheme = theme) }

    /** v1.6.1: like the app theme, the new accent shows everywhere on DataStore's next emission. */
    fun setAccentPalette(accent: AccentPalette) = update { it.copy(accentPalette = accent) }

    private fun update(transform: (Settings) -> Settings) {
        viewModelScope.launch { repository.update(transform) }
    }

    private fun slots(s: Settings, installed: List<InstalledModel>, languages: List<BookLanguage>): List<VoiceSlot> =
        EngineKind.entries.flatMap { kind ->
            languages.map { language ->
                // ProfileResolver's rule, so Settings shows exactly what playback will use.
                val model = ProfileResolver.model(kind, language, s, installed)
                VoiceSlot(kind, language, ProfileResolver.candidates(kind, language, installed), model, s.voiceFor(kind, language))
            }
        }
}
