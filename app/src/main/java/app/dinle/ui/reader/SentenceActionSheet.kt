package app.dinle.ui.reader

import android.content.ClipData
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.repository.BookmarkRepository
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.forBookText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the "Copied" confirmation stays before the row returns to "Copy sentence". */
private const val COPIED_FEEDBACK_MS = 2_000L

/**
 * v1.2: what a long-pressed sentence can do. The sheet stays open after a bookmark toggle; the caller passes the new
 * [bookmarked] / [quote] back in, so the rows always reflect the database.
 */
@Composable
fun SentenceActionSheet(
    sentenceText: String,
    bookmarked: Boolean,
    quote: BookmarkEntity?,
    onToggleBookmark: () -> Unit,
    onSaveQuote: (note: String?) -> Unit,
    onRemoveQuote: () -> Unit,
    onFixPronunciation: () -> Unit,
    onDismiss: () -> Unit,
    /** v1.4 rc2 §13.2: play from this sentence; the caller closes the sheet. */
    onListenFromHere: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    DinleSheet(title = stringResource(R.string.sentence_sheet_title), onDismiss = onDismiss) {
        Text(
            // v1.5.3: a two-line preview reads a <br> line break as a space; Copy keeps the breaks.
            oneLine(sentenceText),
            style = MaterialTheme.typography.bodyMedium.forBookText(),
            fontStyle = FontStyle.Italic,
            color = colors.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )

        // v1.4 rc2 §13.2: the primary action, first in both page-flip modes.
        ActionRow(
            icon = R.drawable.ic_play,
            label = stringResource(R.string.sentence_listen_from_here),
            tint = colors.primary,
            onClick = onListenFromHere,
        )

        val addedLabel = stringResource(R.string.bookmark_added)
        ActionRow(
            icon = if (bookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
            label = stringResource(if (bookmarked) R.string.sentence_bookmark_remove else R.string.sentence_bookmark_add),
            tint = if (bookmarked) colors.primary else colors.onSurfaceVariant,
            onClick = onToggleBookmark,
            modifier = Modifier.semantics { if (bookmarked) stateDescription = addedLabel },
        )

        QuoteRow(quote, onSaveQuote, onRemoveQuote)

        CopyRow(sentenceText)

        ActionRow(
            icon = R.drawable.ic_pronunciation,
            label = stringResource(R.string.sentence_fix_pronunciation),
            tint = colors.onSurfaceVariant,
            onClick = onFixPronunciation,
        )
    }
}

@Composable
private fun QuoteRow(quote: BookmarkEntity?, onSaveQuote: (String?) -> Unit, onRemoveQuote: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var editing by rememberSaveable { mutableStateOf(false) }
    // Keyed on the quote's id: a quote saved or removed elsewhere restarts the draft from the stored note.
    var text by rememberSaveable(quote?.id) { mutableStateOf(quote?.note.orEmpty()) }
    ActionRow(
        icon = R.drawable.ic_format_quote,
        label = stringResource(if (quote == null) R.string.sentence_quote_save else R.string.sentence_quote_edit),
        tint = if (quote != null) colors.primary else colors.onSurfaceVariant,
        onClick = { editing = !editing },
    )
    AnimatedVisibility(visible = editing) {
        Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            OutlinedTextField(
                value = text,
                // Capped while typing so the counter never shows more than the repository will keep.
                onValueChange = { text = it.take(BookmarkRepository.NOTE_MAX_CHARS) },
                label = { Text(stringResource(R.string.quote_note_label)) },
                minLines = 2,
                supportingText = {
                    Text(stringResource(R.string.quote_note_counter, text.length, BookmarkRepository.NOTE_MAX_CHARS))
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (quote != null) {
                    TextButton(onClick = { onRemoveQuote(); editing = false }) {
                        Text(stringResource(R.string.sentence_quote_remove))
                    }
                }
                // The raw text: the repository trims it and stores a blank note as null.
                Button(onClick = { onSaveQuote(text); editing = false }) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

@Composable
private fun CopyRow(sentenceText: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }
    // The clip label is metadata some launchers show; the sheet title names it without new text.
    val clipLabel = stringResource(R.string.sentence_sheet_title)
    ActionRow(
        icon = if (copied) R.drawable.ic_check else R.drawable.ic_content_copy,
        label = stringResource(if (copied) R.string.sentence_copied else R.string.sentence_copy),
        tint = if (copied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipData.newPlainText(clipLabel, sentenceText).toClipEntry())
                copied = true
            }
        },
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** A full-width icon + label row; clickable merges it into one TalkBack node. */
@Composable
private fun ActionRow(
    @DrawableRes icon: Int,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}
