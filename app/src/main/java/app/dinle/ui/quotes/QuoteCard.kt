package app.dinle.ui.quotes

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.db.BookmarkEntity
import app.dinle.ui.common.forBookText
import app.dinle.ui.theme.CardShape

/** Width of the ember bar beside the sentence; drawn behind, so it never reflows the text. */
private val ACCENT_WIDTH = 3.dp

/**
 * One saved sentence. The card is a single TalkBack node (kind, book, chapter, sentence, note, date); the overflow
 * button stays its own node so the item sheet is reachable without a long-press.
 */
@Composable
fun QuoteCard(
    item: BookmarkEntity,
    bookTitle: String,
    removed: Boolean,
    bookExists: Boolean,
    formatDate: (Long) -> String,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val titleLabel = if (removed) stringResource(R.string.quotes_removed_book, bookTitle) else bookTitle
    val chapterLabel = item.chapterTitleSnapshot ?: stringResource(R.string.chapter_number, item.chapterIndex + 1)
    val kindLabel = stringResource(if (item.isQuote) R.string.bookmark_kind_quote else R.string.bookmark_kind_bookmark)
    val noteLabel = stringResource(R.string.bookmark_note)
    val savedLabel = stringResource(R.string.quotes_saved_on, formatDate(item.createdAtEpochMs))
    val itemLabel = stringResource(R.string.quotes_item_title)
    val openLabel = if (bookExists) stringResource(R.string.quotes_open_in_book) else itemLabel
    val note = item.note?.takeIf { it.isNotBlank() }
    val description = listOfNotNull(
        kindLabel, titleLabel, chapterLabel, item.sentenceText,
        note?.let { noteLabel }, note, savedLabel,
    ).joinToString(". ")
    val accent = MaterialTheme.colorScheme.primary

    Surface(shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier
                .semantics(mergeDescendants = true) { contentDescription = description }
                .combinedClickable(
                    onClickLabel = openLabel,
                    onLongClick = onOptions,
                    onLongClickLabel = itemLabel,
                    onClick = onClick,
                )
                .padding(start = 16.dp, top = 4.dp, bottom = 16.dp, end = 4.dp),
        ) {
            Column(Modifier.weight(1f).padding(top = 12.dp).clearAndSetSemantics {}) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(if (item.isQuote) R.drawable.ic_format_quote else R.drawable.ic_bookmark_filled),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        titleLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    chapterLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    item.sentenceText,
                    style = MaterialTheme.typography.bodyLarge.forBookText(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val w = ACCENT_WIDTH.toPx()
                            // On the start side, which is the right in RTL layouts.
                            val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
                            drawRect(accent, topLeft = Offset(x, 0f), size = Size(w, size.height))
                        }
                        .padding(start = 15.dp),
                )
                if (note != null) {
                    Text(
                        noteLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(note, style = MaterialTheme.typography.bodyMedium.forBookText())
                }
                Text(
                    savedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            IconButton(onClick = onOptions) {
                Icon(painterResource(R.drawable.ic_more_vert), contentDescription = itemLabel, modifier = Modifier.size(20.dp))
            }
        }
    }
}
