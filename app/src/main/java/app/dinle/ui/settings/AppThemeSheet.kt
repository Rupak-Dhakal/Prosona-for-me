package app.dinle.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.AccentPalette
import app.dinle.data.AppTheme
import app.dinle.ui.common.AccentSwatches
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle

/**
 * v1.5.2 §2.5: the app theme as a sheet of radio rows, like the language picker: four labels in a segmented button
 * would clip at 200% font scale (N6). v1.6.1: the accent colour sits below, so surface and accent are chosen together.
 * The sheet stays open after a choice (as DinleSheet's do): both apply at once, and the sheet itself re-themes.
 */
@Composable
internal fun AppThemeSheet(
    current: AppTheme,
    accent: AccentPalette,
    onPick: (AppTheme) -> Unit,
    onPickAccent: (AccentPalette) -> Unit,
    onDismiss: () -> Unit,
) {
    DinleSheet(title = stringResource(R.string.settings_app_theme), onDismiss = onDismiss) {
        Column(Modifier.padding(top = 8.dp).selectableGroup()) {
            AppTheme.entries.forEach { theme ->
                RadioRow(stringResource(appThemeName(theme)), theme == current) { onPick(theme) }
            }
        }
        SectionTitle(stringResource(R.string.settings_accent_color))
        AccentSwatches(accent, onPickAccent)
    }
}

@StringRes
internal fun appThemeName(theme: AppTheme): Int = when (theme) {
    AppTheme.SYSTEM -> R.string.app_theme_system
    AppTheme.PAPER -> R.string.app_theme_paper
    AppTheme.NIGHT -> R.string.app_theme_night
    AppTheme.AMOLED -> R.string.app_theme_amoled
}
