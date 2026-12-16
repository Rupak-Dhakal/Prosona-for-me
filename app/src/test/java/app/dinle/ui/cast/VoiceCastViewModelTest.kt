package app.dinle.ui.cast

import app.dinle.core.cast.BookCastAnalysis
import app.dinle.core.cast.CastStyle
import app.dinle.core.cast.DetectedCharacter
import app.dinle.core.cast.SpeakerSpan
import app.dinle.core.cast.VoiceAgeTone
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoiceGender
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.Settings
import app.dinle.data.cast.BookCast
import app.dinle.data.cast.CastCharacter
import app.dinle.data.cast.CastRepository
import app.dinle.data.cast.FakeCastDao
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState
import app.dinle.tts.PreviewAvailability
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** v1.5.0 spec §4 and A4: what Voice cast and Narration show, and that every choice is written, then heard (castChanged). */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceCastViewModelTest {
    private val dao = FakeCastDao().apply { addBook("b", language = "tr") }
    private val repo = CastRepository(dao, clock = { 1L })
    private val book = BookId("b")
    private val settings = MutableStateFlow(Settings())
    private val spoken = mutableListOf<Pair<String, Int>>()
    private var gate: CompletableDeferred<Unit>? = null
    private var released = 0
    private val analyzed = mutableListOf<BookId>()
    private var changed = 0
    private val runtime = MutableStateFlow(EffectivePlaybackState())

    private lateinit var vm: VoiceCastViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        vm = VoiceCastViewModel(
            repository = repo,
            settings = settings,
            previewAvailability = MutableStateFlow(PreviewAvailability.READY),
            speak = { text, voice ->
                spoken += text to voice
                gate?.await()
                true
            },
            releasePreview = { released++ },
            analyze = { analyzed += it },
            onCastChanged = { changed++ },
            bookId = book,
            language = BookLanguage.TR,
            runtime = runtime,
        )
    }

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun analyse() = repo.writeAnalysis(
        book,
        BookCastAnalysis(
            CastStyle.PROSE,
            listOf(
                DetectedCharacter("ayşe", "Ayşe", emptySet(), VoiceGender.FEMALE, VoiceAgeTone.ADULT, 9),
                DetectedCharacter("ali", "Ali", emptySet(), VoiceGender.MALE, VoiceAgeTone.YOUNG, 4),
                DetectedCharacter("ali bey", "Ali Bey", emptySet(), VoiceGender.MALE, VoiceAgeTone.MATURE, 3),
            ),
            listOf(SpeakerSpan(0, 0, 0, 5, "ayşe"), SpeakerSpan(0, 1, 0, 5, "ali"), SpeakerSpan(0, 2, 0, 5, "ali bey")),
        ),
        narratorVoice = Settings().voiceFor(EngineKind.QUALITY, BookLanguage.TR),
    )

    private suspend fun ui(): VoiceCastUi = vm.state.first { it.cast != null }

    /** What PlaybackEngine.runtimeState reports: the engine heard now, and why it is below the choice. */
    private fun playOn(engine: EngineKind, reason: DowngradeReason = DowngradeReason.NONE) {
        runtime.value = EffectivePlaybackState(effectiveEngine = engine, downgradeReason = reason)
    }

    private suspend fun idOf(name: String): Long = ui().characters.first { it.name == name }.id

    @Test
    fun aNewBookIsShownAsBeingAnalysedWithTheDefaults() = runTest {
        val ui = ui()
        assertTrue(ui.analyzing)
        assertEquals(VoiceCastMode.INHERIT, ui.mode)
        assertEquals(VoiceCastMode.SINGLE_VOICE, ui.effectiveMode) // spec v3: the global default is one voice
        assertFalse(ui.effectiveSkipCues)
        assertEquals(Settings().voiceFor(EngineKind.QUALITY, BookLanguage.TR), ui.narratorVoice)
        vm.analyzeIfNeeded()
        assertEquals(listOf(book), analyzed)
    }

    @Test
    fun theDefaultsFromSettingsApplyUntilTheBookPicksItsOwn() = runTest {
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.SINGLE_VOICE, defaultSkipDramaSpeakerCues = true)
        assertEquals(VoiceCastMode.SINGLE_VOICE, vm.state.first { it.defaultMode == VoiceCastMode.SINGLE_VOICE }.effectiveMode)
        assertTrue(ui().effectiveSkipCues)
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        vm.setSkipCues(false)
        val ui = vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE && it.cast?.skipCues == false }
        assertEquals(VoiceCastMode.MULTI_VOICE, ui.effectiveMode)
        assertFalse(ui.effectiveSkipCues)
        assertEquals(2, changed)
    }

    @Test
    fun charactersComeByLineCountAndAPickedVoiceIsLockedAndHeard() = runTest {
        analyse()
        assertEquals(listOf("Ayşe", "Ali", "Ali Bey"), ui().characters.map { it.name })
        vm.setCharacterVoice(idOf("Ali"), 7)
        val ali = vm.state.first { s -> s.characters.any { it.name == "Ali" && it.isUserLocked } }.characters.first { it.name == "Ali" }
        assertEquals(7, ali.voiceId)
        assertEquals(1, changed)
    }

    /** On-device (Kuyucaklı Yusuf): the global Turkish default was voice 5, never cast automatically for Turkish. */
    @Test
    fun aNarratorVoiceNotRecommendedForTheLanguageIsFlaggedAndLeftAsItIs() = runTest {
        settings.value = Settings().withVoice(EngineKind.QUALITY, BookLanguage.TR, 5)
        val flagged = vm.state.first { it.cast != null && it.defaultNarratorVoice == 5 }
        assertEquals(BookLanguage.TR, flagged.language)
        assertEquals(5, flagged.narratorVoice)
        assertTrue(flagged.narratorNotRecommended)
        // Nothing was changed for the user: the setting and the book still say voice 5.
        assertEquals(5, settings.value.voiceFor(EngineKind.QUALITY, BookLanguage.TR))
        assertNull(flagged.cast?.narrator)
        assertEquals(0, changed)
        vm.setNarratorVoice(8)
        assertFalse(vm.state.first { it.cast?.narrator?.voiceId == 8 }.narratorNotRecommended)
    }

    @Test
    fun aRecommendedNarratorVoiceShowsNoHint() = runTest {
        settings.value = Settings().withVoice(EngineKind.QUALITY, BookLanguage.TR, 6)
        assertFalse(vm.state.first { it.cast != null && it.defaultNarratorVoice == 6 }.narratorNotRecommended)
        // English voice 5 is fine for English: the hint follows the book's language, not the voice number.
        assertFalse(VoiceCastUi(defaultNarratorVoice = 5, language = BookLanguage.EN).narratorNotRecommended)
        assertTrue(VoiceCastUi(defaultNarratorVoice = 5, language = BookLanguage.TR).narratorNotRecommended)
    }

    /** On-device: Eco took over during playback, and Voice cast never said the cast waits for Standard. */
    @Test
    fun theFallbackNoteShowsWhilePowerSaverReadsAPersonaBook() = runTest {
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE) // no longer the default (spec v3)
        playOn(EngineKind.ECO)
        val inherited = vm.state.first { it.cast != null && it.engine == EngineKind.ECO }
        assertEquals(VoiceCastMode.INHERIT, inherited.mode) // Use default, resolving to Persona
        assertEquals(VoiceCastMode.MULTI_VOICE, inherited.effectiveMode)
        assertEquals(PersonaFallback.POWER_SAVER, inherited.personaFallback)
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        assertEquals(PersonaFallback.POWER_SAVER, vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }.personaFallback)
    }

    @Test
    fun theFallbackNoteIsHiddenOnStandardOrInSona() = runTest {
        playOn(EngineKind.QUALITY)
        assertNull(vm.state.first { it.cast != null && it.engine == EngineKind.QUALITY }.personaFallback)
        playOn(EngineKind.ECO)
        vm.setMode(VoiceCastMode.SINGLE_VOICE)
        assertNull(vm.state.first { it.engine == EngineKind.ECO && it.mode == VoiceCastMode.SINGLE_VOICE }.personaFallback)
        // Use default, when the default in Settings is Sona.
        vm.setMode(VoiceCastMode.INHERIT)
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.SINGLE_VOICE)
        val inherited = vm.state.first { it.mode == VoiceCastMode.INHERIT && it.defaultMode == VoiceCastMode.SINGLE_VOICE }
        assertNull(inherited.personaFallback)
    }

    @Test
    fun theLiveEngineWinsAndTheSavedChoiceStandsInBeforePlayback() = runTest {
        settings.value = Settings().copy(engine = EngineKind.ECO, defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
        // Nothing played yet: the preferred Power Saver stands in.
        assertEquals(PersonaFallback.POWER_SAVER, vm.state.first { it.cast != null && it.engine == EngineKind.ECO }.personaFallback)
        playOn(EngineKind.QUALITY) // playback is on Standard, whatever was saved
        assertNull(vm.state.first { it.engine == EngineKind.QUALITY }.personaFallback)
        playOn(EngineKind.ECO) // a switch during playback
        assertEquals(PersonaFallback.POWER_SAVER, vm.state.first { it.engine == EngineKind.ECO }.personaFallback)
    }

    /** Auto-Eco says why it took over; the preference stays Standard throughout (only the runtime readout changes). */
    @Test
    fun theFallbackNoteNamesTheAutoEcoCause() = runTest {
        settings.value = Settings().copy(engine = EngineKind.QUALITY, defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
        playOn(EngineKind.ECO, DowngradeReason.THERMAL)
        assertEquals(PersonaFallback.THERMAL, vm.state.first { it.downgradeReason == DowngradeReason.THERMAL }.personaFallback)
        playOn(EngineKind.ECO, DowngradeReason.RUNWAY)
        assertEquals(PersonaFallback.RUNWAY, vm.state.first { it.downgradeReason == DowngradeReason.RUNWAY }.personaFallback)
        assertEquals(EngineKind.QUALITY, settings.value.engine)
    }

    @Test
    fun theListeningSheetAndVoiceCastShareOneFallbackRule() {
        val cast = PersonaAvailability.CAST_AVAILABLE
        assertEquals(PersonaFallback.POWER_SAVER, personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, cast, DowngradeReason.NONE))
        assertEquals(PersonaFallback.POWER_SAVER, personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, cast, DowngradeReason.POWER_SAVER))
        assertEquals(PersonaFallback.THERMAL, personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, cast, DowngradeReason.THERMAL))
        assertEquals(PersonaFallback.RUNWAY, personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, cast, DowngradeReason.RUNWAY))
        assertNull(personaFallback(EngineKind.ECO, VoiceCastMode.SINGLE_VOICE, cast, DowngradeReason.THERMAL))
        assertNull(personaFallback(EngineKind.QUALITY, VoiceCastMode.MULTI_VOICE, cast, DowngradeReason.THERMAL))
        // A book not analyzed yet may still turn out to have a cast; one with none found has nothing to fall back from.
        assertEquals(
            PersonaFallback.POWER_SAVER,
            personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, PersonaAvailability.NOT_ANALYZED, DowngradeReason.NONE),
        )
        assertNull(personaFallback(EngineKind.ECO, VoiceCastMode.MULTI_VOICE, PersonaAvailability.NO_DISTINCT_CAST, DowngradeReason.NONE))
        // The effective mode is what counts: INHERIT resolves through the default before the rule sees it.
        assertEquals(PersonaFallback.POWER_SAVER, VoiceCastUi(defaultMode = VoiceCastMode.MULTI_VOICE, engine = EngineKind.ECO).personaFallback)
        assertNull(VoiceCastUi(defaultMode = VoiceCastMode.SINGLE_VOICE, engine = EngineKind.ECO).personaFallback)
    }

    // ---- A4: Narration's three Persona states, from the analysis and never from the character count ----

    @Test
    fun aBookNotYetAnalyzedOffersPersonaAndPickingItAsksForTheAnalysis() = runTest {
        val ui = ui()
        assertEquals(PersonaAvailability.NOT_ANALYZED, ui.personaAvailability)
        assertTrue(ui.characters.isEmpty())
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        val picked = vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }
        assertTrue(picked.analyzing) // the subtle indicator while the analysis runs
        assertEquals(VoiceCastMode.MULTI_VOICE, picked.narrationSelection)
        assertEquals(listOf(book), analyzed)
        assertEquals(1, changed)
        vm.setMode(VoiceCastMode.SINGLE_VOICE) // Sona needs no analysis
        vm.state.first { it.mode == VoiceCastMode.SINGLE_VOICE }
        assertEquals(listOf(book), analyzed)
    }

    @Test
    fun anAnalyzedBookWithACastSwitchesPersonaInstantly() = runTest {
        analyse()
        assertEquals(PersonaAvailability.CAST_AVAILABLE, vm.state.first { it.cast?.analyzed == true }.personaAvailability)
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        assertEquals(VoiceCastMode.MULTI_VOICE, vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }.narrationSelection)
        assertTrue(analyzed.isEmpty())
    }

    @Test
    fun personaStaysSelectableAndPreservedDuringPowerSaverAndAutoEco() = runTest {
        analyse()
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        playOn(EngineKind.ECO, DowngradeReason.THERMAL)
        val hot = vm.state.first { it.engine == EngineKind.ECO && it.mode == VoiceCastMode.MULTI_VOICE }
        assertEquals(PersonaAvailability.CAST_AVAILABLE, hot.personaAvailability)
        assertEquals(VoiceCastMode.MULTI_VOICE, hot.narrationSelection) // the cast is kept, only heard in one voice
        assertEquals(PersonaFallback.THERMAL, hot.personaFallback)
        vm.setMode(VoiceCastMode.SINGLE_VOICE)
        vm.state.first { it.mode == VoiceCastMode.SINGLE_VOICE }
        vm.setMode(VoiceCastMode.MULTI_VOICE) // still selectable on Power Saver
        assertEquals(VoiceCastMode.MULTI_VOICE, vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }.mode)
        playOn(EngineKind.QUALITY) // Standard is back: the cast is heard again, no note
        assertNull(vm.state.first { it.engine == EngineKind.QUALITY }.personaFallback)
        assertTrue(analyzed.isEmpty())
    }

    /** The old check (`characterCount == 0`) missed this: a lock survives a re-analysis that found no dialogue. */
    @Test
    fun noDistinctCastIsDetectedEvenWithLockedCharacters() = runTest {
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
        analyse()
        vm.setCharacterVoice(idOf("Ali"), 7)
        vm.state.first { s -> s.characters.any { it.isUserLocked } }
        repo.markForReanalysis(book)
        repo.writeAnalysis(book, BookCastAnalysis.EMPTY, narratorVoice = Settings().voiceFor(EngineKind.QUALITY, BookLanguage.TR))
        val none = vm.state.first { it.cast?.analyzed == true && it.cast.style == null }
        assertTrue(none.characters.isNotEmpty())
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, none.personaAvailability)
        assertEquals(VoiceCastMode.SINGLE_VOICE, none.narrationSelection) // what is heard; nothing is written
        assertEquals(VoiceCastMode.INHERIT, none.mode)
        assertNull(none.personaFallback)
        val writes = changed
        vm.setMode(VoiceCastMode.MULTI_VOICE) // Persona is disabled: a stray tap changes nothing
        assertEquals(VoiceCastMode.INHERIT, repo.cast(book)?.mode)
        assertEquals(writes, changed)
        assertTrue(analyzed.isEmpty())
    }

    @Test
    fun personaAvailabilityFollowsTheAnalysisNotTheCharacterCount() {
        val base = BookCast(book, BookLanguage.TR, VoiceCastMode.INHERIT, null, null, analyzed = false, narrator = null, characters = emptyList())
        val locked = listOf(CastCharacter(1, "Ali", emptyList(), VoiceGender.MALE, VoiceAgeTone.ADULT, 7, 0, true))
        assertEquals(PersonaAvailability.NOT_ANALYZED, personaAvailability(null))
        assertEquals(PersonaAvailability.NOT_ANALYZED, personaAvailability(base))
        assertEquals(PersonaAvailability.NOT_ANALYZED, personaAvailability(base.copy(style = CastStyle.DRAMA, analyzedAt = 1L)))
        assertEquals(PersonaAvailability.CAST_AVAILABLE, personaAvailability(base.copy(analyzed = true, style = CastStyle.PROSE, analyzedAt = 1L)))
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, personaAvailability(base.copy(analyzed = true, analyzedAt = 1L)))
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, personaAvailability(base.copy(analyzed = true, analyzedAt = 1L, characters = locked)))
        // Never stamped: not a finished "nothing found", so Persona stays on offer.
        assertEquals(PersonaAvailability.NOT_ANALYZED, personaAvailability(base.copy(analyzed = true)))
    }

    /** A4 truth table: the Sona default reaches only books that follow it; a book's own choice in Room is untouched. */
    @Test
    fun aBooksOwnChoiceOutlivesTheSonaDefault() = runTest {
        assertEquals(VoiceCastMode.SINGLE_VOICE, VoiceCastUi().defaultMode)
        settings.value = Settings() // migrated: Sona
        assertEquals(VoiceCastMode.SINGLE_VOICE, ui().effectiveMode)
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        assertEquals(VoiceCastMode.MULTI_VOICE, vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }.effectiveMode)
        vm.setMode(VoiceCastMode.SINGLE_VOICE)
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
        assertEquals(
            VoiceCastMode.SINGLE_VOICE,
            vm.state.first { it.mode == VoiceCastMode.SINGLE_VOICE && it.defaultMode == VoiceCastMode.MULTI_VOICE }.effectiveMode,
        )
    }

    @Test
    fun theNarratorCanBePickedAndHandedBackToTheDefault() = runTest {
        analyse()
        vm.setNarratorVoice(6)
        assertEquals(6, vm.state.first { it.cast?.narrator != null }.narratorVoice)
        vm.setNarratorVoice(null)
        val ui = vm.state.first { it.cast?.narrator == null }
        assertEquals(ui.defaultNarratorVoice, ui.narratorVoice)
        assertEquals(2, changed)
    }

    @Test
    fun mergingFoldsOneCharacterIntoAnother() = runTest {
        analyse()
        vm.merge(idOf("Ali Bey"), idOf("Ali"))
        val ui = vm.state.first { it.characters.size == 2 }
        val ali = ui.characters.first { it.name == "Ali" }
        assertEquals(listOf("Ali Bey"), ali.aliases)
        assertEquals(7, ali.utteranceCount)
        assertTrue(ali.isUserLocked)
        assertEquals(1, changed)
    }

    @Test
    fun reanalysingKeepsLocksAndQueuesTheBook() = runTest {
        analyse()
        vm.setCharacterVoice(idOf("Ali"), 7)
        vm.reanalyze()
        val ui = vm.state.first { it.analyzing }
        assertTrue(ui.characters.first { it.name == "Ali" }.isUserLocked)
        assertEquals(listOf(book), analyzed)
        assertEquals(2, changed)
    }

    @Test
    fun resettingClearsEveryChoiceAndQueuesTheBook() = runTest {
        analyse()
        vm.setMode(VoiceCastMode.SINGLE_VOICE)
        vm.setCharacterVoice(idOf("Ali"), 7)
        vm.reset()
        val ui = vm.state.first { it.characters.isEmpty() }
        assertEquals(VoiceCastMode.INHERIT, ui.mode)
        assertTrue(ui.analyzing)
        assertEquals(listOf(book), analyzed)
    }

    @Test
    fun aPreviewSpeaksTheBooksLanguageInTheChosenVoiceOneAtATime() = runTest {
        gate = CompletableDeferred()
        vm.preview(3, "Ayşe")
        assertEquals(3, vm.previewing.value)
        vm.preview(5, null) // ignored while the first plays
        gate!!.complete(Unit)
        assertNull(vm.previewing.value)
        vm.preview(5, null)
        assertEquals(listOf("Merhaba, ben Ayşe." to 3, PreviewLines.line(BookLanguage.TR, null) to 5), spoken)
    }

    @Test
    fun closingWaitsForThePreviewThenFreesTheEngine() = runTest {
        gate = CompletableDeferred()
        vm.preview(2, "Ali")
        vm.endPreviews()
        assertEquals(0, released)
        gate!!.complete(Unit)
        assertEquals(1, released)
    }

    @Test
    fun sampleLinesFollowTheBookNotTheApp() {
        assertEquals("Hello, I am Hamlet.", PreviewLines.line(BookLanguage.EN, "Hamlet"))
        assertEquals("Merhaba, ben İsmail.", PreviewLines.line(BookLanguage.TR, "İsmail"))
        assertTrue(PreviewLines.line(BookLanguage.EN, " ").isNotBlank())
    }
}
