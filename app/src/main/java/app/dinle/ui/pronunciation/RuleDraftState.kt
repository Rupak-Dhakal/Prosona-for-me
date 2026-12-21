package app.dinle.ui.pronunciation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.PronunciationReplacer
import app.dinle.core.text.PronunciationRule
import app.dinle.data.db.PronunciationRuleEntity
import app.dinle.data.repository.PronunciationRepository
import app.dinle.data.repository.PronunciationRepository.Companion.toRule
import app.dinle.data.repository.RuleDraft

/** Where a rule applies: global for [language] when [bookId] is null, else one book (whose language is [language]). */
data class RuleScope(val bookId: BookId?, val language: BookLanguage)

/** The editor's fields. Plain snapshot state, saved across rotation; nothing touches the database until Save. */
@Stable
internal class RuleDraftState(
    /** The rule being edited, or null for a new one. */
    val id: Long?,
    scope: RuleScope,
    source: String,
    replacement: String,
    caseSensitive: Boolean,
    /** Kept as is: the editor has no switch for it, the list row does. */
    val enabled: Boolean,
    previewInput: String?,
    attempted: Boolean,
    globalLanguage: BookLanguage = scope.language,
) {
    /** The language "All books" stands for: the last global scope's, kept while a book is chosen instead. */
    var globalLanguage: BookLanguage by mutableStateOf(globalLanguage)
        private set

    private var currentScope: RuleScope by mutableStateOf(scope)
    var scope: RuleScope
        get() = currentScope
        set(value) {
            currentScope = value
            if (value.bookId == null) globalLanguage = value.language
        }
    var source: String by mutableStateOf(source)
    var replacement: String by mutableStateOf(replacement)
    var caseSensitive: Boolean by mutableStateOf(caseSensitive)

    /** The preview's own text once typed in; null = it mirrors [source]. */
    var previewInput: String? by mutableStateOf(previewInput)

    /** Errors show only after a first Save, not while the user is still typing. */
    var attempted: Boolean by mutableStateOf(attempted)
    var saving: Boolean by mutableStateOf(false)
    var sourceRejected: Boolean by mutableStateOf(false)
    var replacementRejected: Boolean by mutableStateOf(false)

    val sourceError: Boolean get() = (attempted && source.isBlank()) || sourceRejected
    val replacementError: Boolean get() = (attempted && replacement.isBlank()) || replacementRejected
    val previewText: String get() = previewInput ?: source

    fun toDraft(): RuleDraft = RuleDraft(
        id = id,
        bookId = scope.bookId,
        language = scope.language,
        source = source,
        replacement = replacement,
        caseSensitive = caseSensitive,
        enabled = enabled,
    )

    companion object {
        fun create(rule: PronunciationRuleEntity?, defaultScope: RuleScope, sampleText: String?): RuleDraftState =
            if (rule == null) {
                RuleDraftState(null, defaultScope, "", "", false, true, sampleText, false)
            } else {
                RuleDraftState(
                    id = rule.id,
                    scope = RuleScope(rule.bookId?.let(::BookId), BookLanguage.fromTag(rule.language) ?: defaultScope.language),
                    source = rule.sourceText,
                    replacement = rule.replacementText,
                    caseSensitive = rule.caseSensitive,
                    enabled = rule.enabled,
                    previewInput = sampleText,
                    attempted = false,
                )
            }

        val Saver: Saver<RuleDraftState, Any> = listSaver<RuleDraftState, Any>(
            save = {
                listOf(
                    it.id ?: NO_ID,
                    it.scope.bookId?.value ?: "",
                    it.scope.language.tag,
                    it.source,
                    it.replacement,
                    it.caseSensitive,
                    it.enabled,
                    it.previewInput ?: "",
                    it.previewInput != null,
                    it.attempted,
                    it.globalLanguage.tag,
                )
            },
            restore = { list ->
                RuleDraftState(
                    id = (list[0] as Long).takeIf { it != NO_ID },
                    scope = RuleScope(
                        (list[1] as String).takeIf { it.isNotEmpty() }?.let(::BookId),
                        BookLanguage.fromTag(list[2] as String) ?: BookLanguage.EN,
                    ),
                    source = list[3] as String,
                    replacement = list[4] as String,
                    caseSensitive = list[5] as Boolean,
                    enabled = list[6] as Boolean,
                    previewInput = (list[7] as String).takeIf { list[8] as Boolean },
                    attempted = list[9] as Boolean,
                    globalLanguage = BookLanguage.fromTag(list[10] as String) ?: BookLanguage.EN,
                )
            },
        )

        private const val NO_ID: Long = -1L
    }
}

/**
 * The replacer the preview speaks with: the enabled rules that would apply in [scope] (global ones of its language,
 * plus the book's own for a book scope), without the stored copy of the rule being edited, plus the draft itself.
 * The draft goes first so it wins ties against an equal stored rule, which Save would merge into it anyway.
 */
internal fun previewReplacer(rules: List<PronunciationRuleEntity>, draft: RuleDraftState): PronunciationReplacer {
    val scope = draft.scope
    val own = if (draft.source.isNotBlank() && draft.replacement.isNotBlank()) {
        listOf(PronunciationRule(draft.source, draft.replacement, draft.caseSensitive, isBookScoped = scope.bookId != null))
    } else {
        emptyList()
    }
    val others = rules
        .filter { it.enabled && it.id != draft.id && inScope(it, scope) }
        .map { it.toRule() }
    return PronunciationReplacer(own + others, scope.language)
}

private fun inScope(rule: PronunciationRuleEntity, scope: RuleScope): Boolean {
    val bookId = scope.bookId ?: return rule.bookId == null && rule.language == scope.language.tag
    return PronunciationRepository.appliesTo(rule, bookId, scope.language)
}
