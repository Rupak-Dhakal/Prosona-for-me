package app.dinle.ui.cast

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.core.model.Book
import kotlinx.coroutines.launch

/**
 * The reader's voice-cast view model for [book], shared by the Listening sheet and Voice cast. Keyed by language too:
 * a language change clears the cast and must not keep previewing in the old voices.
 */
@Composable
fun voiceCastViewModel(container: AppContainer, book: Book): VoiceCastViewModel = viewModel(
    key = "voice-cast-" + book.id.value + "-" + book.language.tag,
    factory = viewModelFactory {
        initializer {
            VoiceCastViewModel(
                repository = container.castRepository,
                settings = container.settingsRepository.settings,
                previewAvailability = container.speechPreview.castAvailability(book.language),
                speak = { text, voice -> container.speechPreview.speakVoice(text, book.language, voice) },
                releasePreview = container.speechPreview::releaseIdle,
                // App scope: leaving the reader must not cancel an analysis the user asked for.
                analyze = { id -> container.appScope.launch { val _ = runCatching { container.castAnalysisBackfill.analyzeNow(id) } } },
                onCastChanged = container.playbackEngine::castChanged,
                bookId = book.id,
                language = book.language,
                runtime = container.playbackEngine.runtimeState,
            )
        }
    },
)
