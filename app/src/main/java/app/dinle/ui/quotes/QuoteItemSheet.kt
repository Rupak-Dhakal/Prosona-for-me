package app.dinle.ui.quotes

import android.content.ClipData
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.repository.BookmarkRepository
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.forBookText
import kotlinx.coroutines.launch

/**
 * Actions on one saved sentence. Works the same for a removed book (only "Open in book" is gone), so it never needs
 * the book itself: everything it shows comes from the row.
 */
@Composable
fun QuoteItemSheet(
    item: BookmarkEntity,
    bookExists: Boolean,
    onOpenInBook: () -> Unit,
    onSaveNote: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val clipLabel = stringResource(R.string.quotes_item_title)
    var copied by rememberSaveable(item.id) { mutableStateOf(false) }
    var editing by rememberSaveable(item.id) { mutableStateOf(false) }
    var draft by rememberSaveable(item.id) { mutableStateOf(item.note.orEmpty()) }
    val max = BookmarkRepository.NOTE_MAX_CHARS

    DinleSheet(title = stringResource(R.string.quotes_item_title), onDismiss = onDismiss) {
        Text(item.sentenceText, style = MaterialTheme.typography.bodyLarge.forBookText(), modifier = Modifier.padding(top = 16.dp))
        if (!bookExists) {
            Text(
                stringResource(R.string.quotes_removed_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        val note = item.note?.takeIf { it.isNotBlank() }
        if (note != null && !editing) {
            Text(
                stringResource(R.string.bookmark_note),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(note, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.size(8.dp))

        if (bookExists) {
            SheetAction(R.drawable.ic_open_in_new, stringResource(R.string.quotes_open_in_book), onClick = onOpenInBook)
        }
        SheetAction(R.drawable.ic_content_copy, stringResource(R.string.sentence_copy)) {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipLabel, item.sentenceText)))
                copied = true
            }
        }
        if (copied) {
            Text(
                stringResource(R.string.sentence_copied),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 40.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (editing) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(max) },
                label = { Text(stringResource(R.string.quote_note_label)) },
                supportingText = { Text(stringResource(R.string.quote_note_counter, draft.length, max)) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = {
                    draft = item.note.orEmpty()
                    editing = false
                }) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = { onSaveNote(draft) }) { Text(stringResource(R.string.action_save)) }
            }
        } else {
            SheetAction(R.drawable.ic_edit, stringResource(R.string.quotes_edit_note)) { editing = true }
        }
        SheetAction(
            R.drawable.ic_delete,
            stringResource(R.string.action_delete),
            tint = MaterialTheme.colorScheme.error,
            onClick = onDelete,
        )
    }
}

/** A full-width action row: 48dp minimum so it stays tappable, and its label wraps at large font scales. */
@Composable
private fun SheetAction(
    @DrawableRes icon: Int,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}
