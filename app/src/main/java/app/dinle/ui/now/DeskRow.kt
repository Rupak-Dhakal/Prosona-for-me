package app.dinle.ui.now

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.common.BookCover
import app.dinle.ui.common.forBookText
import app.dinle.ui.theme.TABULAR_NUMS

/** One "On your desk" book: a small cover, title, author and progress; the whole row opens the reader. */
@Composable
fun DeskRow(item: DeskItem, onOpen: () -> Unit) {
    val book = item.book
    val author = book.author.orEmpty().trim()
    val progressLabel = if (item.started) stringResource(R.string.percent_value, item.percent) else stringResource(R.string.library_new)
    val progressPhrase = if (item.started) stringResource(R.string.library_read_percent, item.percent) else stringResource(R.string.library_new)
    val description = if (author.isNotEmpty()) {
        stringResource(R.string.cd_book_with_author, book.title, author, progressPhrase)
    } else {
        stringResource(R.string.cd_book, book.title, progressPhrase)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clickable(onClickLabel = stringResource(R.string.action_open_book), role = Role.Button, onClick = onOpen)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BookCover(book, Modifier.size(width = 48.dp, height = 72.dp))
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(book.title, style = MaterialTheme.typography.titleSmall.forBookText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (author.isNotEmpty()) {
                Text(
                    author,
                    style = MaterialTheme.typography.bodySmall.forBookText(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                progressLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR_NUMS),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
