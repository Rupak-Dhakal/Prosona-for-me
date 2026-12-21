package app.dinle.ui.pronunciation

import app.dinle.core.model.Book
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.PlaybackState
import app.dinle.core.tts.SynthesisParams
import app.dinle.core.tts.TtsEngine
import app.dinle.data.db.PronunciationRuleEntity
import app.dinle.data.repository.FakePronunciationRuleDao
import app.dinle.data.repository.PronunciationRepository
import app.dinle.playback.EngineHost
import app.dinle.tts.SpeechPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Global tab lists the rules of every book language, not only Turkish and English. */
@OptIn(ExperimentalCoroutinesApi::class)
class PronunciationGlobalRulesTest {
    private object NoEngine : EngineHost {
        override suspend fun acquire(profile: EngineProfile): TtsEngine = error("not used")
        override suspend fun synthesize(profile: EngineProfile, text: String, params: SynthesisParams, isCancelled: () -> Boolean): ShortArray? =
            error("not used")
        override suspend fun release() = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun rule(id: Long, language: BookLanguage) = PronunciationRuleEntity(
        id = id, bookId = null, language = language.tag, sourceText = "w$id", replacementText = "r$id", createdAtEpochMs = id,
    )

    private fun stateFor(rules: List<PronunciationRuleEntity>, check: (PronunciationState) -> Unit) = runTest {
        val preview = SpeechPreview(NoEngine, emptyFlow(), emptyFlow(), MutableStateFlow(PlaybackState()))
        val repository = PronunciationRepository(FakePronunciationRuleDao(rules), backgroundScope + UnconfinedTestDispatcher(testScheduler))
        val vm = PronunciationViewModel(repository, flowOf(emptyList<Book>()), preview)
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        check(vm.state.value)
    }

    @Test
    fun everyBookLanguageHasItsOwnGroupInEditorOrder() {
        stateFor(BookLanguage.entries.mapIndexed { i, language -> rule(i + 1L, language) }) { state ->
            assertEquals(listOf(BookLanguage.TR, BookLanguage.EN, BookLanguage.ES, BookLanguage.DE), state.global.map { it.language })
            state.global.forEach { group -> assertEquals(listOf(group.language.tag), group.rules.map { it.language }) }
        }
    }

    /** With many book languages the tab would be mostly empty headings: a language appears with its first rule. */
    @Test
    fun aLanguageWithoutRulesHasNoSection() {
        stateFor(emptyList()) { state ->
            assertEquals(emptyList<LanguageRules>(), state.global)
            assertFalse(state.hasGlobalRules)
        }
        stateFor(listOf(rule(1, BookLanguage.DE), rule(2, BookLanguage.TR))) { state ->
            assertEquals(listOf(BookLanguage.TR, BookLanguage.DE), state.global.map { it.language })
        }
    }

    @Test
    fun spanishOrGermanRulesAloneAreNotAnEmptyDictionary() {
        for (language in listOf(BookLanguage.ES, BookLanguage.DE)) {
            stateFor(listOf(rule(1, language))) { state ->
                assertTrue("$language", state.hasGlobalRules)
                assertEquals(1, state.global.single { it.language == language }.rules.size)
            }
        }
    }
}
