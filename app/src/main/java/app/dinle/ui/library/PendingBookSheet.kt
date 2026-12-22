package app.dinle.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.R
import app.dinle.core.model.BookId
import app.dinle.ui.common.BOOK_LINK_TYPES
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.forBookText
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.theme.TABULAR_NUMS
import java.text.NumberFormat

/**
 * v1.3 spec §4.2: what a tap on a pending book opens, wherever the book is shown. [onLinked] runs once the EPUB has
 * been linked (the host closes the sheet and says so); a wrong file keeps the sheet open with the reason inline,
 * since a snackbar would sit under the sheet's scrim.
 */
@Composable
fun PendingBookSheet(container: AppContainer, bookId: BookId, onDismiss: () -> Unit, onLinked: () -> Unit) {
    val vm: PendingBookViewModel = viewModel(
        key = "pending:${bookId.value}",
        factory = viewModelFactory {
            initializer {
                PendingBookViewModel(
                    bookId,
                    container.bookRepository,
                    container.positionRepository,
                    container.bookmarkRepository,
                    container.pronunciationRepository,
                    container.epubImporter,
                )
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::link) }
    val close = {
        vm.clearOutcome()
        onDismiss()
    }

    LaunchedEffect(state.outcome) {
        when (state.outcome) {
            PendingOutcome.Linked -> {
                vm.clearOutcome()
                onLinked()
            }
            PendingOutcome.Deleted -> close()
            else -> Unit
        }
    }
    // Linked or deleted somewhere else (another sheet, a restore): nothing is left to offer.
    LaunchedEffect(state.loaded, state.pending, state.busy, state.outcome) {
        if (state.loaded && !state.pending && !state.busy && state.outcome == null) close()
    }

    DinleSheet(title = state.title, onDismiss = close) {
        if (state.author.isNotEmpty()) {
            Text(state.author, style = MaterialTheme.typography.bodyMedium.forBookText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            PendingBadge()
            Text(
                stringResource(R.string.pending_sheet_progress, state.progressPercent),
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        CountLine(stringResource(R.string.pending_sheet_quotes), state.savedCount, Modifier.padding(top = 12.dp))
        CountLine(stringResource(R.string.pending_sheet_rules), state.ruleCount)
        Text(
            stringResource(R.string.pending_sheet_body),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 12.dp),
        )
        val problem = when (val outcome = state.outcome) {
            PendingOutcome.Mismatch -> stringResource(R.string.pending_link_mismatch)
            is PendingOutcome.Failed -> stringResource(R.string.library_import_failed, outcome.reason)
            else -> null
        }
        if (problem != null) {
            Text(
                problem,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = { picker.launch(BOOK_LINK_TYPES) },
            enabled = !state.busy,
            modifier = Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (state.busy) {
                CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
            }
            Text(stringResource(R.string.pending_sheet_link))
        }
        Row(
            Modifier
                .padding(top = 8.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = !state.busy, role = Role.Button) { confirmDelete = true }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_delete),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(end = 16.dp),
            )
            Text(stringResource(R.string.pending_sheet_delete), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
        }
    }

    if (confirmDelete) {
        PendingDeleteDialog(
            onConfirm = {
                confirmDelete = false
                vm.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** D7: deleting always asks first. Spec §4.4: the quotes stay in the archive, the book's own rules go. */
@Composable
fun PendingDeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(stringResource(R.string.pending_delete_title)) },
        text = { Text(stringResource(R.string.pending_delete_body)) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.pending_delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** "EPUB pending": a small tonal label, not a button. It wraps rather than clip at large font scales. */
@Composable
fun PendingBadge(modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier,
    ) {
        Text(
            stringResource(R.string.library_epub_pending),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun CountLine(label: String, count: Int, modifier: Modifier = Modifier) {
    val locale = LocalResources.current.configuration.locales[0]
    val number = remember(count, locale) { NumberFormat.getIntegerInstance(locale).format(count) }
    Row(
        modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 16.dp))
        Text(number, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS))
    }
}
