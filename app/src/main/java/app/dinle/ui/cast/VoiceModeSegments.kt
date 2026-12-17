package app.dinle.ui.cast

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode

/**
 * Sona | Persona (| Use default): A4's Narration axis. The Listening sheet and Settings show two; Voice cast adds the
 * third, which hands the book back to the default in Settings. Labels wrap rather than clip at large font sizes and
 * stay inside their segment beside the check mark ([fitBesideSegmentIcon]); every segment takes the row's height
 * ([equalHeight]), so a label on two lines never pushes one segment above the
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
                modifier = Modifier.fillMaxHeight().heightIn(min = ButtonDefaults.MinHeight),
                enabled = mode != VoiceCastMode.MULTI_VOICE || personaEnabled,
                contentPadding = SEGMENT_CONTENT_PADDING,
                label = {
                    Column(Modifier.fitBesideSegmentIcon(), horizontalAlignment = Alignment.CenterHorizontally) {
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

/** Even padding on all sides, so a label that wraps at 200% keeps the same gap from the border at top and bottom. */
private val SEGMENT_CONTENT_PADDING = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

/**
 * Material 3 1.5.0's SegmentedButton measures its label with the full inner width but draws it after an icon slot
 * (the check mark plus its spacing; half of it when no check shows). A short label never notices. A label that wraps
 * (the Turkish "Persona / Karakter sesleri" at 200%) fills the whole width and so spills past the segment's border by
 * the slot. Measuring the label without the slot keeps it inside, and the row's intrinsic height (equalHeight) still
 * matches, because intrinsics measure through this same modifier.
 */
internal fun Modifier.fitBesideSegmentIcon(): Modifier = layout { measurable, constraints ->
    val slot = (SegmentedButtonDefaults.IconSize + SEGMENT_ICON_SPACING).roundToPx()
    val maxWidth = segmentLabelMaxWidth(constraints.maxWidth, slot, constraints.hasBoundedWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, maxWidth), maxWidth = maxWidth))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** Material's private IconSpacing beside a segment's check mark (SegmentedButton.kt, material3 1.5.0). */
private val SEGMENT_ICON_SPACING = 8.dp

/** The width a segment label may take once the icon slot is set aside; never negative, unbounded stays unbounded. */
internal fun segmentLabelMaxWidth(maxWidth: Int, slot: Int, bounded: Boolean = true): Int =
    if (bounded) (maxWidth - slot).coerceAtLeast(0) else maxWidth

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
