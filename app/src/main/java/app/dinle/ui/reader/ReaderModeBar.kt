package app.dinle.ui.reader

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dinle.R

/** From this font scale the mode labels stack under their icons (the ListenBar's threshold). */
internal const val MODE_BAR_LARGE_FONT_SCALE: Float = 1.5f

/** Each segment's horizontal padding, shared with `ReaderModeBarFitTest`. */
internal const val MODE_SEGMENT_PADDING_DP: Float = 8f

/** The row's side padding, shared with `ReaderModeBarFitTest`. */
internal const val MODE_BAR_SIDE_PADDING_DP: Float = 16f

/** The smallest size a mode label shrinks to before it would have to clip. */
internal const val MODE_LABEL_MIN_SP: Float = 10f

/** The icon beside (or above, at large font scale) each mode label, and the gap to the label. */
internal const val MODE_ICON_DP: Float = 18f
internal const val MODE_ICON_GAP_DP: Float = 6f

/**
 * The row's height is chosen from the font scale alone, never from content or mode (the ListenBar rule): switching
 * modes never moves the text above, and every segment fills the same height, so the top border never steps.
 */
internal fun modeBarRowHeight(fontScale: Float): Dp = if (fontScale >= MODE_BAR_LARGE_FONT_SCALE) 72.dp else 48.dp

/**
 * The bar's own surface. `surface` is the palette's background: pure #000000 on the AMOLED (Black) palette, so the bar
 * adds no grey wash there; the selected segment alone is lifted (secondaryContainer).
 */
internal fun ColorScheme.readerModeSurface(): Color = surface

private data class ModeItem(val mode: ReaderMode, @StringRes val label: Int, @DrawableRes val icon: Int)

private val MODE_ITEMS = listOf(
    ModeItem(ReaderMode.LISTEN, R.string.reader_mode_listen, R.drawable.ic_headphones),
    ModeItem(ReaderMode.SYNC, R.string.reader_mode_sync, R.drawable.ic_graphic_eq),
    ModeItem(ReaderMode.READ, R.string.reader_mode_read, R.drawable.ic_tab_now),
)

/**
 * Listen | Sync | Read (Dinle | Takip | Oku), docked at the very bottom of the reader above the navigation bar. Labels
 * stay on one line and shrink in steps rather than clip (the Contents tabs' rule); at 200% they stand under their
 * icons so each keeps its full share of the width.
 */
@Composable
internal fun ReaderModeBar(mode: ReaderMode, onSelect: (ReaderMode) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val stacked = fontScale >= MODE_BAR_LARGE_FONT_SCALE
    val barLabel = stringResource(R.string.cd_reader_modes)
    Surface(color = colors.readerModeSurface(), modifier = modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawLine(colors.outlineVariant, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = MODE_BAR_SIDE_PADDING_DP.dp, vertical = 8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(
                Modifier.fillMaxWidth().height(modeBarRowHeight(fontScale)).semantics { contentDescription = barLabel },
            ) {
                MODE_ITEMS.forEachIndexed { i, item ->
                    SegmentedButton(
                        selected = mode == item.mode,
                        onClick = { onSelect(item.mode) },
                        shape = SegmentedButtonDefaults.itemShape(i, MODE_ITEMS.size),
                        modifier = Modifier.fillMaxHeight(),
                        contentPadding = PaddingValues(horizontal = MODE_SEGMENT_PADDING_DP.dp, vertical = 4.dp),
                        // No check mark: the selected fill already says which, and the icon names the mode.
                        icon = {},
                        label = { ModeLabel(stringResource(item.label), item.icon, stacked) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeLabel(text: String, @DrawableRes icon: Int, stacked: Boolean) {
    if (stacked) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(MODE_ICON_DP.dp))
            ShrinkingLabel(text)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(MODE_ICON_DP.dp))
            Spacer(Modifier.width(MODE_ICON_GAP_DP.dp))
            ShrinkingLabel(text, Modifier.weight(1f, fill = false))
        }
    }
}

/** One line, shrinking down to [MODE_LABEL_MIN_SP] rather than ellipsizing; a label that fits never grows. */
@Composable
private fun ShrinkingLabel(text: String, modifier: Modifier = Modifier) {
    val largest = LocalTextStyle.current.fontSize.takeIf { it.isSp } ?: MaterialTheme.typography.labelLarge.fontSize
    Text(
        text,
        maxLines = 1,
        softWrap = false,
        modifier = modifier,
        autoSize = TextAutoSize.StepBased(minFontSize = MODE_LABEL_MIN_SP.sp, maxFontSize = largest, stepSize = 0.5.sp),
    )
}
