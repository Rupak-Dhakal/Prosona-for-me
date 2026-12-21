package app.dinle.ui.models

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.common.DinleSheet

/** Spec §10.8: a voice package comes as an archive file or as its unpacked folder. */
@Composable
fun AddVoiceSheet(onFile: () -> Unit, onFolder: () -> Unit, onDismiss: () -> Unit) {
    DinleSheet(title = stringResource(R.string.voices_add), onDismiss = onDismiss) {
        Choice(R.drawable.ic_file, stringResource(R.string.voices_add_file), stringResource(R.string.voices_add_file_help), onFile)
        Choice(R.drawable.ic_folder, stringResource(R.string.voices_add_folder), stringResource(R.string.voices_add_folder_help), onFolder)
    }
}

@Composable
private fun Choice(@DrawableRes icon: Int, title: String, help: String, onClick: () -> Unit) {
    // Material 3 1.5.0 moved the headline into the trailing `content` lambda and onto the Expressive layout. The
    // arguments below pin the legacy item's look: square corners in every state (no press morph), 16 dp sides and
    // 8 dp top/bottom, and a 16 dp icon-to-text gap (the new layout's built-in 12 dp + 4 dp).
    val square = RectangleShape
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.padding(end = LEGACY_LEADING_GAP_EXTRA))
        },
        supportingContent = { Text(help) },
        shapes = ListItemDefaults.shapes(
            shape = square,
            selectedShape = square,
            pressedShape = square,
            focusedShape = square,
            hoveredShape = square,
            draggedShape = square,
        ),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(title)
    }
}

private val LEGACY_LEADING_GAP_EXTRA = 4.dp
