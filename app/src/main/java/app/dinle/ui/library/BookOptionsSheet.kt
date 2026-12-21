package app.dinle.ui.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.data.repository.Shelf
import app.dinle.domain.library.ShelfStatus
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.settings.LanguageSheet
import app.dinle.ui.settings.bookLanguageOptions

private val STATUS_OPTIONS = listOf(
    ShelfStatus.UNREAD to R.string.status_unread,
    ShelfStatus.READING to R.string.status_reading,
    ShelfStatus.FINISHED to R.string.status_finished,
)

/**
 * Everything a long press on a book offers: open (or, for a pending book, link its EPUB), status, shelves, language and
 * remove. Stays open after a choice.
 */
@Composable
fun BookOptionsSheet(
    item: LibraryItem,
    shelves: List<Shelf>,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onStatus: (ShelfStatus) -> Unit,
    onShelves: (Set<Long>) -> Unit,
    onNewShelf: () -> Unit,
    onLanguage: (BookLanguage) -> Unit,
    onRemove: () -> Unit,
) {
    var pickingLanguage by rememberSaveable { mutableStateOf(false) }
    DinleSheet(title = item.book.title, onDismiss = onDismiss) {
        ActionRow(
            // v1.3: a pending book has nothing to open; this row offers to link its EPUB instead.
            label = stringResource(if (item.epubMissing) R.string.pending_sheet_link else R.string.action_open),
            color = MaterialTheme.colorScheme.onSurface,
            trailingIcon = R.drawable.ic_chevron_right,
            onClick = onOpen,
        )

        SectionTitle(stringResource(R.string.library_status))
        Column(Modifier.selectableGroup()) {
            STATUS_OPTIONS.forEach { (status, label) ->
                RadioRow(stringResource(label), selected = item.status == status, onClick = { onStatus(status) })
            }
        }

        SectionTitle(stringResource(R.string.library_shelves))
        if (shelves.isEmpty()) {
            Text(
                stringResource(R.string.library_no_shelves),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onNewShelf, modifier = Modifier.padding(top = 4.dp)) {
                Text(stringResource(R.string.library_new_shelf))
            }
        } else {
            shelves.forEach { shelf ->
                val checked = shelf.id in item.shelfIds
                CheckRow(shelf.name, checked) { now ->
                    onShelves(if (now) item.shelfIds + shelf.id else item.shelfIds - shelf.id)
                }
            }
        }

        SectionTitle(stringResource(R.string.library_book_language))
        ActionRow(
            label = languageName(item.book.language),
            color = MaterialTheme.colorScheme.onSurface,
            trailingIcon = R.drawable.ic_chevron_right,
            onClick = { pickingLanguage = true },
        )

        ActionRow(
            label = stringResource(R.string.library_remove_book),
            color = MaterialTheme.colorScheme.error,
            leadingIcon = R.drawable.ic_delete,
            onClick = onRemove,
            modifier = Modifier.padding(top = 16.dp),
        )
    }

    // Over the options, which stay open after a choice like every other row of theirs.
    if (pickingLanguage) {
        LanguageSheet(
            title = stringResource(R.string.library_book_language),
            options = bookLanguageOptions,
            current = item.book.language,
            onPick = { language ->
                pickingLanguage = false
                onLanguage(language)
            },
            onDismiss = { pickingLanguage = false },
        )
    }
}

@Composable
private fun ActionRow(
    label: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIcon: Int? = null,
    @DrawableRes trailingIcon: Int? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(painterResource(leadingIcon), contentDescription = null, tint = color, modifier = Modifier.padding(end = 16.dp))
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color, modifier = Modifier.weight(1f))
        if (trailingIcon != null) {
            Icon(painterResource(trailingIcon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}
