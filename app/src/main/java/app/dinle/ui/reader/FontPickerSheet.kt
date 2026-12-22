package app.dinle.ui.reader

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.fonts.CustomFont
import app.dinle.fonts.CustomFontRepository
import app.dinle.fonts.FontCatalog
import app.dinle.fonts.FontImportResult
import app.dinle.fonts.FontRejection
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.library.languageName
import java.io.IOException
import kotlinx.coroutines.launch

/**
 * v1.4 spec §4.3: the import action, then My fonts (when any) and the five bundled sections. Each name is drawn in
 * its own face with a short Turkish-and-English sample, so the choice is made by eye; a font without some letters of
 * [bookLanguage] says that the phone fills them in. Like every app sheet it stays
 * open after a choice; [onSelect] writes `fontId`.
 */
@Composable
fun FontPickerSheet(
    selectedId: String,
    fonts: CustomFontRepository,
    bookLanguage: BookLanguage?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val custom by fonts.fonts.collectAsStateWithLifecycle()
    val entries = remember(custom) { fontPickerEntries(custom) }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<FontImportMessage?>(null) }
    var pendingDelete by remember { mutableStateOf<CustomFont?>(null) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            message = null
            scope.launch {
                val result = importSafely(fonts, uri, resolver)
                importing = false
                message = result.message()
                result.fontIdToSelect()?.let(onSelect)
            }
        }
    }

    DinleSheet(title = stringResource(R.string.font_title), onDismiss = onDismiss, scrollable = false) {
        LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
            item(key = "import") {
                ImportRow(importing, onClick = { launcher.launch(FONT_IMPORT_MIME_TYPES) })
            }
            item(key = "message") { ImportMessage(message) }
            items(entries, key = { it.key }) { entry ->
                when (entry) {
                    is FontPickerEntry.Section -> SectionTitle(stringResource(entry.category.titleRes()))
                    is FontPickerEntry.BuiltIn -> FontRow(
                        name = entry.font.displayName,
                        family = entry.font.family,
                        selected = entry.font.id == selectedId,
                        onSelect = { onSelect(entry.font.id) },
                        note = bookLanguage?.takeIf { it in entry.font.systemLettersFor }
                            ?.let { stringResource(R.string.font_system_letters, languageName(it)) },
                    )
                    is FontPickerEntry.Custom -> FontRow(
                        name = entry.font.displayName,
                        family = customFamily(fonts, entry.font),
                        selected = entry.font.id == selectedId,
                        onSelect = { onSelect(entry.font.id) },
                        onDelete = { pendingDelete = entry.font },
                    )
                }
            }
        }
    }

    pendingDelete?.let { font ->
        DeleteFontDialog(
            name = font.displayName,
            onConfirm = {
                pendingDelete = null
                message = null
                // The repository moves an active font's setting back to Literata itself (edge case 2).
                scope.launch { fonts.delete(font.sha256) }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun ImportRow(importing: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = !importing, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (importing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Text(
            stringResource(R.string.font_import),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

/** The outcome of the last import, announced by TalkBack as it appears. Empty (zero height) until there is one. */
@Composable
private fun ImportMessage(message: FontImportMessage?) {
    val text = message?.let { m -> if (m.fontName != null) stringResource(m.text, m.fontName) else stringResource(m.text) }
    // The live region is always in the tree, so the text appearing inside it is what TalkBack announces.
    Box(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        if (text != null) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun FontRow(
    name: String,
    family: FontFamily,
    selected: Boolean,
    onSelect: () -> Unit,
    note: String? = null,
    onDelete: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = family),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.font_preview_sample),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = family),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (selected) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete) {
                Icon(
                    painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(R.string.cd_font_delete, name),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DeleteFontDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(stringResource(R.string.font_delete_title)) },
        text = { Text(stringResource(R.string.font_delete_body, name)) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.font_delete_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** An imported font's face for its row; Literata when the file is gone or will not load (the row stays usable). */
private fun customFamily(fonts: CustomFontRepository, font: CustomFont): FontFamily = try {
    fonts.loadFamily(font)
} catch (e: RuntimeException) {
    Log.w(TAG, "font ${font.sha256} has no preview: ${e.message}")
    null
} ?: FontCatalog.default.family

/**
 * The repository maps unreadable documents to UNREADABLE itself; this also covers what a provider can throw before
 * the first byte (a revoked grant, a malformed uri), so a bad pick shows a message instead of crashing the reader.
 * Cancellation is not caught: it is neither an IOException nor one of these.
 */
private suspend fun importSafely(fonts: CustomFontRepository, uri: Uri, resolver: ContentResolver): FontImportResult = try {
    fonts.import(uri, resolver)
} catch (e: IOException) {
    Log.w(TAG, "font import failed: ${e.message}")
    FontImportResult.Rejected(FontRejection.UNREADABLE)
} catch (e: SecurityException) {
    Log.w(TAG, "font import lost its grant: ${e.message}")
    FontImportResult.Rejected(FontRejection.UNREADABLE)
} catch (e: IllegalArgumentException) {
    Log.w(TAG, "font import got a bad document: ${e.message}")
    FontImportResult.Rejected(FontRejection.UNREADABLE)
}

private const val TAG = "FontPickerSheet"
