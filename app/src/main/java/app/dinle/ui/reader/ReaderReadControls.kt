package app.dinle.ui.reader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.ui.common.BookDirection
import app.dinle.ui.common.progressSpan

/** How far into [book] the reading place (chapter [chapterIndex], offset [offset]) is, 0..1; null for a textless book. */
internal fun bookFraction(book: Book, chapterIndex: Int, offset: Int): Float? {
    val total = book.totalChars
    if (total <= 0 || chapterIndex !in book.chapters.indices) return null
    val chapter = book.chapters[chapterIndex]
    return ((chapter.startCharInBook + offset.coerceIn(0, chapter.charCount)).toFloat() / total).coerceIn(0f, 1f)
}

/** The whole percent shown for [fraction]: floor, so 100% means the very end, never "100%" a page early. */
internal fun readPercent(fraction: Float): Int = if (fraction >= 1f) 100 else (fraction * 100f).toInt().coerceIn(0, 99)

/**
 * Read mode's bottom chrome: how far into the book, and a bookmark on the reading place's sentence. No audio at all.
 * Contents and Text & theme stay in the top bar and brightness in its strip, as in every mode, so nothing is shown
 * twice. Opaque `surface` (#000000 on AMOLED). The percent row always holds a line, so its height never changes.
 */
@Composable
internal fun ReaderReadControls(
    /** The bar runs like the pages it counts: from the right in a right-to-left book. */
    bookRtl: Boolean,
    fraction: Float?,
    bookmarked: Boolean,
    canBookmark: Boolean,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.readerModeSurface(), modifier = modifier) {
        Column(Modifier.fillMaxWidth()) {
            BookDirection(bookRtl) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clearAndSetSemantics {}
                        .drawBehind {
                            drawRect(colors.outlineVariant)
                            if (fraction != null) {
                                val span = progressSpan(fraction, size.width, layoutDirection)
                                drawRect(colors.primary, Offset(span.start, 0f), Size(span.endInclusive - span.start, size.height))
                            }
                        },
                )
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Balances the bookmark button, so the percent sits in the middle.
                Spacer(Modifier.size(48.dp))
                Text(
                    fraction?.let { stringResource(R.string.library_read_percent, readPercent(it)) }.orEmpty(),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onToggleBookmark, enabled = canBookmark) {
                    Icon(
                        painterResource(if (bookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark),
                        contentDescription = stringResource(if (bookmarked) R.string.sentence_bookmark_remove else R.string.sentence_bookmark_add),
                    )
                }
            }
        }
    }
}
