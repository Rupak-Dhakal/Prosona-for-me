package app.dinle.ui.cast

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode
import app.dinle.ui.common.AdaptiveSegments
import app.dinle.ui.common.SegmentOption

/**
 * Sona | Persona (| Use default): A4's Narration axis. The Listening sheet and Settings show two; Voice cast adds the
 * third, which hands the book back to the default in Settings. The row stacks when a word would not fit
 * ([AdaptiveSegments]). [personaEnabled] false greys Persona out (no distinct dialogue found); [subtitles] adds a calm
 * second line.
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
    val sona = SegmentOption(
        VoiceCastMode.SINGLE_VOICE,
        stringResource(R.string.cast_mode_single),
        subtitle = if (subtitles) stringResource(R.string.cast_mode_single_sub) else null,
    )
    val persona = SegmentOption(
        VoiceCastMode.MULTI_VOICE,
        stringResource(R.string.cast_mode_multi),
        subtitle = if (subtitles) stringResource(R.string.cast_mode_multi_sub) else null,
        enabled = personaEnabled,
    )
    val default = SegmentOption(VoiceCastMode.INHERIT, stringResource(R.string.cast_mode_default))
    AdaptiveSegments(if (includeDefault) listOf(sona, persona, default) else listOf(sona, persona), selected, onPick, modifier)
}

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
