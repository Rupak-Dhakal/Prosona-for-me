package app.dinle.ui.pronunciation

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.data.db.PronunciationRuleEntity

/**
 * One rule: "source → replacement" with its badges (tap to edit), an enabled switch and a delete button. [showScope]
 * adds a scope badge, for lists that mix book and global rules (the reader's sheet).
 */
@Composable
internal fun RuleRow(
    rule: PronunciationRuleEntity,
    showScope: Boolean,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    val description = stringResource(R.string.pron_rule_cd, rule.sourceText, rule.replacementText)
    val enabledLabel = stringResource(R.string.pron_rule_enabled)
    val scopeBadge: String? = when {
        !showScope -> null
        rule.bookId != null -> stringResource(R.string.pron_scope_this_book)
        else -> stringResource(globalScopeLabel(BookLanguage.fromTag(rule.language) ?: BookLanguage.EN))
    }
    val caseBadge: String? = if (rule.caseSensitive) stringResource(R.string.pron_badge_case) else null
    val badges: List<String> = listOfNotNull(scopeBadge, caseBadge)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The arrow is visual; TalkBack reads "X, spoken as Y" and then the badges, merged by clickable.
        Column(
            Modifier
                .weight(1f)
                .heightIn(min = 72.dp)
                .clickable(onClick = onEdit)
                .semantics { contentDescription = description }
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                stringResource(R.string.pron_rule_arrow, rule.sourceText, rule.replacementText),
                style = MaterialTheme.typography.bodyLarge,
                color = if (rule.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
            if (badges.isNotEmpty()) {
                FlowRow(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    badges.forEach { RuleBadge(it) }
                }
            }
        }
        Switch(
            checked = rule.enabled,
            onCheckedChange = onToggle,
            modifier = Modifier.semantics { contentDescription = enabledLabel },
        )
        IconButton(onClick = onDelete) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.pron_delete))
        }
    }
}

@Composable
private fun RuleBadge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** "All Turkish books" / "All English books" / "All Spanish books" / "All German books". */
internal fun globalScopeLabel(language: BookLanguage): Int = when (language) {
    BookLanguage.TR -> R.string.pron_scope_global_tr
    BookLanguage.EN -> R.string.pron_scope_global_en
    BookLanguage.ES -> R.string.pron_scope_global_es
    BookLanguage.DE -> R.string.pron_scope_global_de
}

/** Turkish first, then the rest as declared: the Global tab's sections and the editor's scopes list alike. */
internal val globalLanguageOrder: List<BookLanguage> = BookLanguage.entries.sortedBy { it != BookLanguage.TR }

/** The Global tab's section title. */
@StringRes
internal fun globalGroupTitle(language: BookLanguage): Int = when (language) {
    BookLanguage.TR -> R.string.pron_group_tr
    BookLanguage.EN -> R.string.pron_group_en
    BookLanguage.ES -> R.string.pron_group_es
    BookLanguage.DE -> R.string.pron_group_de
}
