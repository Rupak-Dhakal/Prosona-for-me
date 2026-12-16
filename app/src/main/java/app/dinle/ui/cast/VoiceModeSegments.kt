package app.dinle.ui.cast

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode

/**
 * Sona | Persona (| Use default): A4's Narration axis. The Listening sheet and Settings show two; Voice cast adds the
 * third, which hands the book back to the default in Settings. Labels wrap rather than clip at large font sizes, and
 * every segment takes the row's height ([equalHeight]), so a label on two lines never pushes one segment above the
 * others. [personaEnabled] false greys Persona out (no distinct dialogue found); [subtitles] adds a calm second line.
 */
@Composable
fun VoiceModeSegments(
    selected: VoiceCastMode,
    onPick: (VoiceCastMode) -> Unit,
    modifier: Modifier = Modifier,
    includeDefault: Boolean = false,
    personaEnabled: Boolean = true,
    subtitles: Boolean = false,
) {
    val options = buildList<Triple<VoiceCastMode, Int, Int?>> {
        add(Triple(VoiceCastMode.SINGLE_VOICE, R.string.cast_mode_single, R.string.cast_mode_single_sub))
        add(Triple(VoiceCastMode.MULTI_VOICE, R.string.cast_mode_multi, R.string.cast_mode_multi_sub))
        if (includeDefault) add(Triple(VoiceCastMode.INHERIT, R.string.cast_mode_default, null))
    }
    SingleChoiceSegmentedButtonRow(modifier.equalHeight()) {
        options.forEachIndexed { i, (mode, label, sub) ->
            SegmentedButton(
                selected = selected == mode,
                onClick = { onPick(mode) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.fillMaxHeight(),
                enabled = mode != VoiceCastMode.MULTI_VOICE || personaEnabled,
                label = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(label), textAlign = TextAlign.Center)
                        if (subtitles && sub != null) {
                            Text(stringResource(sub), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                        }
                    }
                },
            )
        }
    }
}

/**
 * A full-width segmented row as tall as its tallest segment: each segment adds `Modifier.fillMaxHeight()`. Without it
 * the Turkish "Varsayılanı kullan" wrapped and stood taller than its neighbours, so the top border stepped.
 */
fun Modifier.equalHeight(): Modifier = fillMaxWidth().height(IntrinsicSize.Min)

@Composable
internal fun modeName(mode: VoiceCastMode): String = stringResource(
    when (mode) {
        VoiceCastMode.SINGLE_VOICE -> R.string.cast_mode_single
        VoiceCastMode.INHERIT -> R.string.cast_mode_default
        VoiceCastMode.MULTI_VOICE -> R.string.cast_mode_multi
    },
)

/** The calm note for a [PersonaFallback]: the Listening sheet and Voice cast say the same thing. */
@StringRes
fun PersonaFallback.noteRes(): Int = when (this) {
    PersonaFallback.POWER_SAVER -> R.string.narration_fallback_power_saver
    PersonaFallback.THERMAL -> R.string.narration_fallback_thermal
    PersonaFallback.RUNWAY -> R.string.narration_fallback_runway
}
