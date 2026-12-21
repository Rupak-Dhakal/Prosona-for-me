package app.dinle.ui.pronunciation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.core.model.BookLanguage
import app.dinle.data.db.PronunciationRuleEntity
import app.dinle.data.repository.RuleSaveResult
import app.dinle.tts.PreviewAvailability
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.library.languageName
import app.dinle.ui.settings.LanguageSheet
import app.dinle.ui.settings.bookLanguageOptions
import app.dinle.ui.theme.CardShape

/** Which scopes the editor offers. */
internal sealed interface ScopePicker {
    /** From Settings: every book of a language, or any book of the library. */
    data class Library(val books: List<Book>) : ScopePicker

    /** From the reader: this book, or the global rules of its language. */
    data class ForBook(val book: Book) : ScopePicker
}

/**
 * The rule editor's body, shared by the dictionary screen's sheet and the reader's sheet: scope, the two fields,
 * case matching, a live preview (derived from the fields, no writes) and Save / Cancel. [rules] is every stored rule.
 */
@Composable
internal fun RuleEditor(
    draft: RuleDraftState,
    picker: ScopePicker,
    vm: RuleEditingViewModel,
    rules: List<PronunciationRuleEntity>,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
) {
    val currentOnSaved by rememberUpdatedState(onSaved)
    fun submit() {
        draft.attempted = true
        if (draft.saving || draft.source.isBlank() || draft.replacement.isBlank()) return
        draft.saving = true
        vm.save(draft.toDraft()) { result ->
            draft.saving = false
            when (result) {
                is RuleSaveResult.Saved -> currentOnSaved()
                RuleSaveResult.BlankSource -> {
                    draft.sourceRejected = true
                }
                RuleSaveResult.BlankReplacement -> {
                    draft.replacementRejected = true
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.pron_scope))
        when (picker) {
            is ScopePicker.Library -> LibraryScopes(draft, picker.books)
            is ScopePicker.ForBook -> BookScopes(draft, picker.book)
        }

        OutlinedTextField(
            value = draft.source,
            onValueChange = {
                draft.source = it
                draft.sourceRejected = false
            },
            label = { Text(stringResource(R.string.pron_source_label)) },
            supportingText = {
                Text(stringResource(if (draft.sourceError) R.string.pron_field_required else R.string.pron_source_help))
            },
            isError = draft.sourceError,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
        )
        OutlinedTextField(
            value = draft.replacement,
            onValueChange = {
                draft.replacement = it
                draft.replacementRejected = false
            },
            label = { Text(stringResource(R.string.pron_replacement_label)) },
            supportingText = if (draft.replacementError) {
                { Text(stringResource(R.string.pron_field_required)) }
            } else {
                null
            },
            isError = draft.replacementError,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )

        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(top = 8.dp)
                .toggleable(value = draft.caseSensitive, role = Role.Switch, onValueChange = { draft.caseSensitive = it })
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(stringResource(R.string.pron_case_sensitive), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.pron_case_sensitive_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Switch(checked = draft.caseSensitive, onCheckedChange = null)
        }

        SectionTitle(stringResource(R.string.pron_preview))
        PreviewCard(draft, vm, rules)

        FlowRow(
            Modifier.fillMaxWidth().padding(top = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            Button(onClick = { submit() }, enabled = !draft.saving) { Text(stringResource(R.string.action_save)) }
        }
    }
}

/**
 * One global scope, whose language the shared picker changes, then the books: the list stays short however many book
 * languages there are. The global language is kept while a book is chosen, so going back finds it again.
 */
@Composable
private fun LibraryScopes(draft: RuleDraftState, books: List<Book>) {
    var pickingLanguage by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.selectableGroup()) {
        ScopeRadio(globalScopeLabel(draft.globalLanguage), draft.scope.bookId == null) {
            draft.scope = RuleScope(null, draft.globalLanguage)
        }
        LanguageRow(draft.globalLanguage, onClick = { pickingLanguage = true })
        books.forEach { book ->
            ScopeRadio(book.title, draft.scope.bookId == book.id) { draft.scope = RuleScope(book.id, book.language) }
        }
    }
    if (pickingLanguage) {
        LanguageSheet(
            title = stringResource(R.string.library_book_language),
            options = bookLanguageOptions,
            current = draft.globalLanguage,
            onPick = { language ->
                pickingLanguage = false
                draft.scope = RuleScope(null, language)
            },
            onDismiss = { pickingLanguage = false },
        )
    }
}

/** Under the global scope's label: its language, and a chevron to the picker. Picking one selects that scope. */
@Composable
private fun LanguageRow(language: BookLanguage, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = RADIO_LABEL_START, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.library_book_language),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(languageName(language), style = MaterialTheme.typography.bodyLarge)
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Where a [ScopeRadio]'s label starts: the 20 dp radio (it takes no touch target of its own) and its 12 dp gap. */
private val RADIO_LABEL_START: Dp = 32.dp

@Composable
private fun BookScopes(draft: RuleDraftState, book: Book) {
    val isBook = draft.scope.bookId != null
    FlowRow(
        Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = isBook,
            onClick = { draft.scope = RuleScope(book.id, book.language) },
            label = { Text(stringResource(R.string.pron_scope_this_book)) },
        )
        FilterChip(
            selected = !isBook,
            onClick = { draft.scope = RuleScope(null, book.language) },
            label = { Text(globalScopeLabel(book.language)) },
        )
    }
}

@Composable
private fun ScopeRadio(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun PreviewCard(draft: RuleDraftState, vm: RuleEditingViewModel, rules: List<PronunciationRuleEntity>) {
    val scope = draft.scope
    val input = draft.previewText
    val replacer = remember(rules, draft.id, scope, draft.source, draft.replacement, draft.caseSensitive) {
        previewReplacer(rules, draft)
    }
    val spoken = remember(replacer, input) { replacer.apply(input) }
    val matches = remember(replacer, input) { replacer.matches(input) }
    val availability by remember(vm, scope.language) { vm.availability(scope.language) }
        .collectAsStateWithLifecycle(initialValue = null)
    val speaking by vm.speaking.collectAsStateWithLifecycle()

    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { draft.previewInput = it },
                label = { Text(stringResource(R.string.pron_preview_input)) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (input.isNotBlank()) {
                PreviewLine(stringResource(R.string.pron_preview_before), input)
                PreviewLine(stringResource(R.string.pron_preview_after), spoken)
                val status = when {
                    matches.isEmpty() -> R.string.pron_preview_no_match
                    matches.any { it.overridesGlobal } -> R.string.pron_preview_overrides
                    else -> null
                }
                if (status != null) {
                    Text(
                        stringResource(status),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            OutlinedButton(
                onClick = { vm.listen(input, scope.language, replacer) },
                enabled = availability == PreviewAvailability.READY && !speaking && input.isNotBlank(),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Icon(painterResource(R.drawable.ic_volume_up), contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pron_preview_listen))
            }
            val hint = when (availability) {
                PreviewAvailability.NO_VOICE -> R.string.pron_preview_no_voice
                PreviewAvailability.BUSY -> R.string.pron_preview_busy
                else -> null
            }
            if (hint != null) {
                Text(
                    stringResource(hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/** A label over a value, read as one item by TalkBack. */
@Composable
private fun PreviewLine(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
