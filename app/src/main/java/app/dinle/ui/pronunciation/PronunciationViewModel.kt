package app.dinle.ui.pronunciation

import androidx.lifecycle.viewModelScope
import app.dinle.core.model.Book
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.StarterPack
import app.dinle.core.text.StarterPronunciationPacks
import app.dinle.data.db.PronunciationRuleEntity
import app.dinle.data.repository.PronunciationRepository
import app.dinle.tts.SpeechPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** One book's own rules, for the "By book" tab. */
data class BookRules(val book: Book, val rules: List<PronunciationRuleEntity>)

/** v1.4.1 §3.4: a starter pack and how many of its rules are not in the dictionary yet. */
data class StarterPackStatus(val pack: StarterPack, val missing: Int) {
    val total: Int get() = pack.rules.size
    val allAdded: Boolean get() = missing == 0
}

/** The global rules of one language, for the "Global" tab. */
data class LanguageRules(val language: BookLanguage, val rules: List<PronunciationRuleEntity>)

data class PronunciationState(
    /** One group per book language, empty ones included, in [globalLanguageOrder]. */
    val global: List<LanguageRules> = globalLanguageOrder.map { LanguageRules(it, emptyList()) },
    val byBook: List<BookRules> = emptyList(),
    /** The library, by title: the editor's scope choices. */
    val books: List<Book> = emptyList(),
    val starterPacks: List<StarterPackStatus> = StarterPronunciationPacks.all.map { StarterPackStatus(it, it.rules.size) },
) {
    val hasGlobalRules: Boolean get() = global.any { it.rules.isNotEmpty() }
}

/** The dictionary screen opened from Settings: every rule, global ones by language and book ones by book. */
class PronunciationViewModel(
    repository: PronunciationRepository,
    books: Flow<List<Book>>,
    preview: SpeechPreview,
) : RuleEditingViewModel(repository, preview) {
    val state: StateFlow<PronunciationState> = combine(repository.rules, books) { rules, library ->
        val sorted = library.sortedBy { it.title.lowercase() }
        val byBookId = rules.filter { it.bookId != null }.groupBy { it.bookId }
        PronunciationState(
            global = globalLanguageOrder.map { language ->
                LanguageRules(language, rules.filter { it.bookId == null && it.language == language.tag })
            },
            // Book rules cascade with their book, so every group has a title.
            byBook = sorted.mapNotNull { book -> byBookId[book.id.value]?.let { BookRules(book, it) } },
            books = sorted,
            starterPacks = StarterPronunciationPacks.all.map {
                StarterPackStatus(it, PronunciationRepository.missingCount(it, rules))
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PronunciationState())
}
