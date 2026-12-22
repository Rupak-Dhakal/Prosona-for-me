package app.dinle.ui.journal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.ui.common.BookCover
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.forBookText

/** This year's finished books as a small shelf; an empty year gets a warm line rather than a blank. */
@Composable
fun FinishedShelf(books: List<Book>, onOpen: (Book) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.journal_finished_title))
        if (books.isEmpty()) {
            Text(
                stringResource(R.string.journal_finished_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(books, key = { it.id.value }) { book -> FinishedBook(book, onOpen = { onOpen(book) }) }
            }
        }
    }
}

@Composable
private fun FinishedBook(book: Book, onOpen: () -> Unit) {
    val description = stringResource(R.string.cd_book, book.title, stringResource(R.string.status_finished))
    Column(
        Modifier
            .width(72.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClickLabel = stringResource(R.string.action_open_book), role = Role.Button, onClick = onOpen)
            // The clickable above keeps its role and action; the cover and title below collapse into one label.
            .clearAndSetSemantics { contentDescription = description }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BookCover(book, Modifier.size(width = 64.dp, height = 96.dp))
        Text(
            book.title,
            style = MaterialTheme.typography.bodySmall.forBookText(),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
    }
}
