package app.dinle.ui.reader

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.dinle.R
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.ui.common.AdaptiveSegments
import app.dinle.ui.common.SegmentOption

/** A4 Rhythm: Calm · Natural · Brisk, in the Listening sheet and Settings. It shapes pauses and pace, never the text. */
@Composable
fun RhythmSegments(selected: ProsodyPreset, onPick: (ProsodyPreset) -> Unit, modifier: Modifier = Modifier) {
    AdaptiveSegments(
        ProsodyPreset.entries.map { SegmentOption(it, stringResource(rhythmLabel(it))) },
        selected,
        onPick,
        modifier,
    )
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
