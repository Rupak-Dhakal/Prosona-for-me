package app.dinle.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.Book

/** The book in the player while a session exists. [playing]: PREPARING, PLAYING or BUFFERING (else PAUSED). */
data class MiniPlayerItem(val book: Book, val playing: Boolean)

/**
 * v1.1 T2: one row above the bottom navigation on Library and Journal. Tapping the row opens the reader; the button
 * pauses or resumes. It grows with the font scale instead of clipping.
 */
@Composable
fun MiniPlayerBar(item: MiniPlayerItem, onOpen: () -> Unit, onPlayPause: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.cd_mini_player, item.book.title)
    val state = stringResource(if (item.playing) R.string.state_playing else R.string.library_paused)
    Column(modifier.fillMaxWidth()) {
    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .clickable(onClickLabel = stringResource(R.string.action_open_book), role = Role.Button, onClick = onOpen)
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                    stateDescription = state
                }
                .heightIn(min = 64.dp)
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(item.book, Modifier.size(width = 32.dp, height = 48.dp))
            Text(
                item.book.title,
                style = MaterialTheme.typography.titleSmall.forBookText(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            IconButton(onClick = onPlayPause, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(if (item.playing) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = stringResource(if (item.playing) R.string.cd_pause else R.string.cd_resume),
                )
            }
        }
    }
    }
}
