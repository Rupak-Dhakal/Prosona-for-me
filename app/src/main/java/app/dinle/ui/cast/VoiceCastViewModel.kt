package app.dinle.ui.cast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.Settings
import app.dinle.data.cast.BookCast
import app.dinle.data.cast.CastCharacter
import app.dinle.data.cast.CastRepository
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState
import app.dinle.tts.PreviewAvailability
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A4: whether Narration can offer Persona for a book, read from its analysis (never from its character count). */
enum class PersonaAvailability {
    /** The current analyzer has not read the book: Persona is on offer, and picking it asks for the analysis now. */
    NOT_ANALYZED,

    /** Analyzed, with a cast: Persona switches instantly. */
    CAST_AVAILABLE,

    /** Analyzed, and no distinct character dialogue found: Persona is disabled, even if locked characters remain. */
    NO_DISTINCT_CAST,
}

/**
 * A4: a lock outlives every re-analysis, so a book whose latest analysis found no dialogue can still list characters;
 * only the stored style says whether a cast was found. A stamp-less "analyzed" book is not a finished "nothing found".
 */
fun personaAvailability(cast: BookCast?): PersonaAvailability = when {
    cast == null || !cast.analyzed -> PersonaAvailability.NOT_ANALYZED
    cast.style != null -> PersonaAvailability.CAST_AVAILABLE
    cast.analyzedAt != null -> PersonaAvailability.NO_DISTINCT_CAST
    else -> PersonaAvailability.NOT_ANALYZED
}

/**
 * A4: why a Persona book is heard in one voice right now. The lighter voice reads in one voice; the cast itself is
 * kept. POWER_SAVER keeps its legacy name and now means "the lighter voice with no safety-net cause" (no main voice
 * installed for the language).
 */
enum class PersonaFallback { POWER_SAVER, THERMAL, RUNWAY }

/**
 * The calm note under Narration: due exactly when the lighter voice is in use and the book would otherwise be read in
 * several voices (its own Persona, or Use default resolving to it). The automatic safety net names its cause; any other
 * lighter-voice run reads as the plain note. One rule for the Listening sheet and Voice cast, so the two can never
 * disagree.
 */
fun personaFallback(
    engine: EngineKind,
    effectiveMode: VoiceCastMode,
    availability: PersonaAvailability,
    reason: DowngradeReason,
): PersonaFallback? = when {
    engine != EngineKind.ECO || effectiveMode != VoiceCastMode.MULTI_VOICE -> null
    availability == PersonaAvailability.NO_DISTINCT_CAST -> null
    reason == DowngradeReason.THERMAL -> PersonaFallback.THERMAL
    reason == DowngradeReason.RUNWAY -> PersonaFallback.RUNWAY
    else -> PersonaFallback.POWER_SAVER
}

/** What the Listening sheet's Voices section and the Voice cast screen show for one book. */
data class VoiceCastUi(
    /** Null until the first read, or when the book is gone. */
    val cast: BookCast? = null,
    val defaultMode: VoiceCastMode = VoiceCastMode.SINGLE_VOICE,
    val defaultSkipCues: Boolean = false,
    /** The default Quality voice of the book's language: the narrator's voice unless it is picked here. */
    val defaultNarratorVoice: Int = 0,
    val preview: PreviewAvailability = PreviewAvailability.NO_VOICE,
    /** The book's language, which decides which voices are recommended. */
    val language: BookLanguage = BookLanguage.EN,
    /** The engine reading now: playback's runtime engine once it has one, else the one chosen in Settings. */
    val engine: EngineKind = EngineKind.QUALITY,
    /** Why playback runs below the user's choice (PlaybackEngine.runtimeState); never written back to a preference. */
    val downgradeReason: DowngradeReason = DowngradeReason.NONE,
) {
    val mode: VoiceCastMode get() = cast?.mode ?: VoiceCastMode.INHERIT
    val effectiveMode: VoiceCastMode get() = mode.takeIf { it != VoiceCastMode.INHERIT } ?: defaultMode
    val effectiveSkipCues: Boolean get() = cast?.skipCues ?: defaultSkipCues
    val narratorVoice: Int get() = cast?.narrator?.voiceId ?: defaultNarratorVoice

    /**
     * Device fix 8: the narrator reads in a voice never cast automatically for this language (Turkish voice 5 has a
     * scraping noise), so the row says so. Nothing is changed for the user, globally or for the book.
     */
    val narratorNotRecommended: Boolean
        get() = VoiceCatalog.isAudited(language) && !VoiceCatalog.profile(language, narratorVoice).autoCastEligible
    val personaAvailability: PersonaAvailability get() = personaAvailability(cast)

    /** What Narration shows selected: Persona only where a cast can be heard or still be found. Nothing is written. */
    val narrationSelection: VoiceCastMode
        get() = if (personaAvailability == PersonaAvailability.NO_DISTINCT_CAST) VoiceCastMode.SINGLE_VOICE else effectiveMode

    /** The calm note while the lighter voice reads a Persona book in one voice (see [personaFallback]). */
    val personaFallback: PersonaFallback? get() = personaFallback(engine, effectiveMode, personaAvailability, downgradeReason)
    val analyzing: Boolean get() = cast != null && !cast.analyzed
    val characters: List<CastCharacter> get() = cast?.characters.orEmpty()
}

/**
 * v1.5.0 spec §4: one book's voice cast, for the reader's Listening sheet and the Voice cast screen. Every write
 * goes through [CastRepository] and then [onCastChanged], so a playing book is heard with the change from its current
 * sentence on. Analysis runs through [analyze], outside this view model, so leaving the reader does not stop it.
 */
class VoiceCastViewModel(
    private val repository: CastRepository,
    private val settings: Flow<Settings>,
    previewAvailability: Flow<PreviewAvailability>,
    private val speak: suspend (text: String, voiceId: Int) -> Boolean,
    private val releasePreview: suspend () -> Unit,
    private val analyze: (BookId) -> Unit,
    private val onCastChanged: () -> Unit,
    private val bookId: BookId,
    private val language: BookLanguage,
    /** PlaybackEngine.runtimeState: the live engine (null before the first Play), ahead of the saved choice. */
    runtime: Flow<EffectivePlaybackState> = flowOf(EffectivePlaybackState()),
) : ViewModel() {
    val state: StateFlow<VoiceCastUi> =
        combine(repository.observe(bookId), settings, previewAvailability, runtime) { cast, s, preview, live ->
            VoiceCastUi(
                cast = cast,
                defaultMode = s.defaultVoiceCastMode,
                defaultSkipCues = s.defaultSkipDramaSpeakerCues,
                defaultNarratorVoice = s.voiceFor(EngineKind.QUALITY, language),
                preview = preview,
                language = language,
                engine = live.effectiveEngine ?: s.engine,
                downgradeReason = live.downgradeReason,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VoiceCastUi())

    private val _previewing = MutableStateFlow<Int?>(null)

    /** The voice being previewed now, if any. */
    val previewing: StateFlow<Int?> = _previewing.asStateFlow()
    private var previewJob: Job? = null

    /**
     * Opening Voice cast asks for this book's analysis now, ahead of the background queue, and frees the narrator's
     * voice if a character holds it (the default voice may have changed since the analysis).
     */
    fun analyzeIfNeeded() {
        analyze(bookId)
        viewModelScope.launch { if (freeNarrator()) onCastChanged() }
    }

    /**
     * A4 Narration. Persona on a book the analyzer has not read yet asks for its analysis now, ahead of the background
     * queue; on a book whose analysis found no dialogue it is disabled, so a stray call changes nothing.
     */
    fun setMode(mode: VoiceCastMode) {
        viewModelScope.launch {
            val availability = personaAvailability(repository.cast(bookId))
            if (mode == VoiceCastMode.MULTI_VOICE && availability == PersonaAvailability.NO_DISTINCT_CAST) return@launch
            repository.setMode(bookId, mode)
            onCastChanged()
            if (mode == VoiceCastMode.MULTI_VOICE && availability == PersonaAvailability.NOT_ANALYZED) analyze(bookId)
        }
    }

    fun setSkipCues(skip: Boolean) = write { repository.setSkipCues(bookId, skip) }

    fun setNarratorVoice(voiceId: Int?) = write {
        repository.setNarratorVoice(bookId, voiceId)
        freeNarrator()
    }

    fun setCharacterVoice(characterId: Long, voiceId: Int) = write { repository.setCharacterVoice(characterId, voiceId) }

    fun merge(fromId: Long, intoId: Long) = write { repository.merge(bookId, fromId, intoId) }

    /** Locks and choices stay; the book is read again with the current analyzer. */
    fun reanalyze() = write(thenAnalyze = true) { repository.markForReanalysis(bookId) }

    fun reset() = write(thenAnalyze = true) { repository.reset(bookId) }

    /** Speaks [name]'s sample line (or the narrator's, for a null name) in [voiceId]; a second tap waits its turn. */
    fun preview(voiceId: Int, name: String?) {
        if (previewJob?.isActive == true) return
        previewJob = viewModelScope.launch {
            _previewing.value = voiceId
            try {
                // Whether the sample played changes nothing here: a failed preview just ends the busy state.
                val _ = speak(PreviewLines.line(language, name), voiceId)
            } finally {
                _previewing.value = null
            }
        }
    }

    /** The Voice cast screen closed: free the engine its previews loaded. */
    fun endPreviews() {
        viewModelScope.launch {
            previewJob?.join()
            releasePreview()
        }
    }

    private suspend fun freeNarrator(): Boolean =
        repository.ensureNarratorFree(bookId, settings.first().voiceFor(EngineKind.QUALITY, language))

    private fun write(thenAnalyze: Boolean = false, block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            onCastChanged()
            if (thenAnalyze) analyze(bookId)
        }
    }
}

/** Sample lines in the book's language (not the app's): a Turkish voice previews Turkish text. */
internal object PreviewLines {
    fun line(language: BookLanguage, name: String?): String = when (language) {
        BookLanguage.EN -> if (name.isNullOrBlank()) "The evening was quiet, and the lamps were lit one by one along the street." else "Hello, I am $name."
        BookLanguage.TR -> if (name.isNullOrBlank()) "Akşam sessizdi; sokak boyunca lambalar birer birer yandı." else "Merhaba, ben $name."
        BookLanguage.ES -> if (name.isNullOrBlank()) "La tarde era tranquila y las farolas se encendían una a una a lo largo de la calle." else "Hola, soy $name."
        BookLanguage.DE -> if (name.isNullOrBlank()) "Der Abend war still, und entlang der Straße gingen die Laternen eine nach der anderen an." else "Hallo, ich bin $name."
    }
}
