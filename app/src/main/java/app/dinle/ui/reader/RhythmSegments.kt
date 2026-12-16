package app.dinle.ui.reader

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.dinle.R
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.ui.cast.equalHeight

/** A4 Rhythm: Calm · Natural · Brisk, in the Listening sheet and Settings. It shapes pauses and pace, never the text. */
@Composable
fun RhythmSegments(selected: ProsodyPreset, onPick: (ProsodyPreset) -> Unit, modifier: Modifier = Modifier) {
    val presets = ProsodyPreset.entries
    SingleChoiceSegmentedButtonRow(modifier.equalHeight()) {
        presets.forEachIndexed { i, preset ->
            SegmentedButton(
                selected = selected == preset,
                onClick = { onPick(preset) },
                shape = SegmentedButtonDefaults.itemShape(i, presets.size),
                modifier = Modifier.fillMaxHeight(),
                label = { Text(stringResource(rhythmLabel(preset)), textAlign = TextAlign.Center) },
            )
        }
    }
}

@StringRes
fun rhythmLabel(preset: ProsodyPreset): Int = when (preset) {
    ProsodyPreset.CALM -> R.string.prosody_calm
    ProsodyPreset.NATURAL -> R.string.prosody_natural
    ProsodyPreset.BRISK -> R.string.prosody_brisk
}

/** One calm line under the row, about the preset chosen. */
@StringRes
fun rhythmHelp(preset: ProsodyPreset): Int = when (preset) {
    ProsodyPreset.CALM -> R.string.prosody_calm_help
    ProsodyPreset.NATURAL -> R.string.prosody_natural_help
    ProsodyPreset.BRISK -> R.string.prosody_brisk_help
}
