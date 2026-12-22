package app.dinle.ui.now

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.tts.PlaybackStatus
import app.dinle.domain.library.BookProgress
import app.dinle.playback.PlaybackEngine
import app.dinle.ui.common.BookCover
import app.dinle.ui.common.forBookText
import app.dinle.ui.common.minutesText
import app.dinle.ui.common.progressSpan
import app.dinle.ui.theme.CardShape
import app.dinle.ui.theme.TABULAR_NUMS

/**
 * The book to pick up: the one in the player, else the one read last. Pause/resume only, because starting playback
 * needs the reader's viewport; "Open" takes the reader there.
 */
@Composable
fun HeroCard(item: HeroItem, onOpen: () -> Unit, onPause: () -> Unit, onResume: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val active = item.playerStatus in PlaybackEngine.ACTIVE
    val paused = item.playerStatus == PlaybackStatus.PAUSED
    Surface(color = colors.surfaceContainerLow, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = stringResource(R.string.action_open_book), role = Role.Button, onClick = onOpen)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            ) {
                BookCover(item.book, Modifier.size(width = 72.dp, height = 108.dp))
                Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(if (item.playerStatus != null) R.string.now_continue_listening else R.string.now_continue_reading),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(item.book.title, style = MaterialTheme.typography.titleMedium.forBookText(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val chapterTitle = item.book.chapters.getOrNull(item.chapterIndex)?.title.orEmpty()
                    Text(
                        chapterTitle.ifBlank { stringResource(R.string.chapter_number, item.chapterIndex + 1) },
                        style = MaterialTheme.typography.bodySmall.forBookText(),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ProgressLine(item.percent, Modifier.padding(top = 6.dp))
                    item.remaining?.chapterMinutes?.let { minutes ->
                        RemainingLine(stringResource(R.string.now_left_chapter, minutesText(minutes)))
                    }
                    item.remaining?.bookMinutes?.let { minutes ->
                        RemainingLine(stringResource(R.string.now_left_book, minutesText(minutes)))
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onOpen) { Text(stringResource(R.string.action_open)) }
                if (active || paused) {
                    FilledTonalIconButton(
                        onClick = if (active) onPause else onResume,
                        modifier = Modifier.padding(start = 8.dp).size(48.dp),
                    ) {
                        Icon(
                            painterResource(if (active) R.drawable.ic_pause else R.drawable.ic_play),
                            contentDescription = stringResource(if (active) R.string.cd_pause else R.string.cd_resume),
                        )
                    }
                }
            }
        }
    }
}

/** A thin drawn bar plus the percent; the bar is decorative because the number says the same. */
@Composable
private fun ProgressLine(percent: Int, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fraction = BookProgress.fraction(percent)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(3.dp)
                .clearAndSetSemantics {}
                .drawBehind {
                    drawRect(colors.outlineVariant)
                    // Fills from the UI's start edge, like Material's own progress bar.
                    val span = progressSpan(fraction, size.width, layoutDirection)
                    drawRect(colors.primary, Offset(span.start, 0f), Size(span.endInclusive - span.start, size.height))
                },
        )
        Text(
            stringResource(R.string.percent_value, percent),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = TABULAR_NUMS),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun RemainingLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TABULAR_NUMS),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
