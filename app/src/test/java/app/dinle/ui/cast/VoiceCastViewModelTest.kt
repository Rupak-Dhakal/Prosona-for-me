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
import app.dinle.data.cast.CastRepository
import app.dinle.data.cast.FakeCastDao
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

/** v1.5.0 spec §4: what Voice cast shows, and that every choice is written, then heard (castChanged). */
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
    private val activeEngine = MutableStateFlow<EngineKind?>(null)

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
            activeEngine = activeEngine,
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

    /** On-device: Eco took over during playback, and Voice cast never said the cast waits for Quality. */
    @Test
    fun theEcoHintShowsWhileEcoReadsAMultiVoiceBook() = runTest {
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE) // no longer the default (spec v3)
        activeEngine.value = EngineKind.ECO
        val inherited = vm.state.first { it.cast != null && it.engine == EngineKind.ECO }
        assertEquals(VoiceCastMode.INHERIT, inherited.mode) // Use default, resolving to Multi-voice
        assertEquals(VoiceCastMode.MULTI_VOICE, inherited.effectiveMode)
        assertTrue(inherited.showsEcoHint)
        vm.setMode(VoiceCastMode.MULTI_VOICE)
        assertTrue(vm.state.first { it.mode == VoiceCastMode.MULTI_VOICE }.showsEcoHint)
    }

    @Test
    fun theEcoHintIsHiddenOnQualityOrInSingleVoice() = runTest {
        activeEngine.value = EngineKind.QUALITY
        assertFalse(vm.state.first { it.cast != null && it.engine == EngineKind.QUALITY }.showsEcoHint)
        activeEngine.value = EngineKind.ECO
        vm.setMode(VoiceCastMode.SINGLE_VOICE)
        assertFalse(vm.state.first { it.engine == EngineKind.ECO && it.mode == VoiceCastMode.SINGLE_VOICE }.showsEcoHint)
        // Use default, when the default in Settings is Single voice.
        vm.setMode(VoiceCastMode.INHERIT)
        settings.value = Settings().copy(defaultVoiceCastMode = VoiceCastMode.SINGLE_VOICE)
        val inherited = vm.state.first { it.mode == VoiceCastMode.INHERIT && it.defaultMode == VoiceCastMode.SINGLE_VOICE }
        assertFalse(inherited.showsEcoHint)
    }

    @Test
    fun theLiveEngineWinsAndTheSavedChoiceStandsInBeforePlayback() = runTest {
        settings.value = Settings().copy(engine = EngineKind.ECO, defaultVoiceCastMode = VoiceCastMode.MULTI_VOICE)
        assertTrue(vm.state.first { it.cast != null && it.engine == EngineKind.ECO }.showsEcoHint) // nothing played yet
        activeEngine.value = EngineKind.QUALITY // playback is on Quality, whatever was saved
        assertFalse(vm.state.first { it.engine == EngineKind.QUALITY }.showsEcoHint)
        activeEngine.value = EngineKind.ECO // Auto-Eco or a switch during playback
        assertTrue(vm.state.first { it.engine == EngineKind.ECO }.showsEcoHint)
    }

    @Test
    fun theListeningSheetAndVoiceCastShareOneEcoRule() {
        assertTrue(ecoHintVisible(EngineKind.ECO, VoiceCastMode.MULTI_VOICE))
        assertFalse(ecoHintVisible(EngineKind.ECO, VoiceCastMode.SINGLE_VOICE))
        assertFalse(ecoHintVisible(EngineKind.QUALITY, VoiceCastMode.MULTI_VOICE))
        assertFalse(ecoHintVisible(EngineKind.QUALITY, VoiceCastMode.SINGLE_VOICE))
        // The effective mode is what counts: INHERIT resolves through the default before the rule sees it.
        assertTrue(VoiceCastUi(defaultMode = VoiceCastMode.MULTI_VOICE, engine = EngineKind.ECO).showsEcoHint)
        assertFalse(VoiceCastUi(defaultMode = VoiceCastMode.SINGLE_VOICE, engine = EngineKind.ECO).showsEcoHint)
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
