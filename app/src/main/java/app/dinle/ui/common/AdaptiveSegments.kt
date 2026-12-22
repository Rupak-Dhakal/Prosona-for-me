package app.dinle.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/** One choice of an [AdaptiveSegments]: its [label], and a calm second line when [subtitle] is given. */
data class SegmentOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null,
    val enabled: Boolean = true,
)

/**
 * A single choice that never breaks a word. It is Material's segmented row while the longest word of every option fits
 * its equal share; otherwise (large text, a narrow window, a long language) the options stack as full-width rows with
 * the same colours, radio role and selection. Labels may still wrap between words in either form.
 *
 * [showCheck] false drops the check mark from the row, where the selected fill already says which. The stack always
 * shows it, because its rows have the room.
 */
@Composable
fun <T> AdaptiveSegments(
    options: List<SegmentOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = SEGMENT_PADDING,
    showCheck: Boolean = true,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelLarge
    val subtitleStyle = MaterialTheme.typography.labelSmall
    // The measurer is in the keys: it is a new one when the density, the font scale or the font resolver changes.
    val wordWidths = remember(options, measurer, density, labelStyle, subtitleStyle) {
        options.map { option ->
            maxOf(
                measurer.longestWordPx(option.label, labelStyle),
                option.subtitle?.let { measurer.longestWordPx(it, subtitleStyle) } ?: 0f,
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val reserved = with(density) { segmentReservedWidth(horizontalPadding, showCheck).toPx() }
        if (segmentedLabelsFit(wordWidths, constraints.maxWidth.toFloat(), reserved)) {
            SegmentRow(options, selected, onSelect, horizontalPadding, showCheck)
        } else {
            SegmentStack(options, selected, onSelect)
        }
    }
}

@Composable
private fun <T> SegmentRow(
    options: List<SegmentOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    horizontalPadding: Dp,
    showCheck: Boolean,
) {
    SingleChoiceSegmentedButtonRow(Modifier.equalHeight()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option.value == selected,
                onClick = { onSelect(option.value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.fillMaxHeight().heightIn(min = ButtonDefaults.MinHeight),
                enabled = option.enabled,
                // Even padding on all sides, so a label that wraps keeps the same gap from the border.
                contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = SEGMENT_VERTICAL_PADDING),
                icon = { if (showCheck) SegmentedButtonDefaults.Icon(option.value == selected) },
                label = {
                    Column(
                        if (showCheck) Modifier.fitBesideSegmentIcon() else Modifier,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        SegmentText(option, TextAlign.Center)
                    }
                },
            )
        }
    }
}

/** The same choice as full-width rows sharing one outline, each with at least 48 dp of its own. */
@Composable
private fun <T> SegmentStack(options: List<SegmentOption<T>>, selected: T, onSelect: (T) -> Unit) {
    val colors = SegmentedButtonDefaults.colors()
    Column(
        Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(-SegmentedButtonDefaults.BorderWidth),
    ) {
        options.forEachIndexed { i, option ->
            val active = option.value == selected
            // Unselected rows stay transparent, as in Material's row: the AMOLED palette keeps its pure black.
            val container = when {
                active && option.enabled -> colors.activeContainerColor
                active -> colors.disabledActiveContainerColor
                option.enabled -> colors.inactiveContainerColor
                else -> colors.disabledInactiveContainerColor
            }
            val content = when {
                active && option.enabled -> colors.activeContentColor
                active -> colors.disabledActiveContentColor
                option.enabled -> colors.inactiveContentColor
                else -> colors.disabledInactiveContentColor
            }
            val border = when {
                active && option.enabled -> colors.activeBorderColor
                active -> colors.disabledActiveBorderColor
                option.enabled -> colors.inactiveBorderColor
                else -> colors.disabledInactiveBorderColor
            }
            Surface(
                selected = active,
                onClick = { onSelect(option.value) },
                modifier = Modifier
                    .fillMaxWidth()
                    // The selected row's outline is drawn over its neighbours' shared edges.
                    .zIndex(if (active) 1f else 0f)
                    .semantics { role = Role.RadioButton },
                enabled = option.enabled,
                shape = stackShape(i, options.size),
                color = container,
                contentColor = content,
                border = SegmentedButtonDefaults.borderStroke(border),
            ) {
                Row(
                    Modifier
                        .heightIn(min = STACK_ROW_MIN_HEIGHT)
                        .padding(horizontal = STACK_PADDING, vertical = SEGMENT_VERTICAL_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(SEGMENT_ICON_SPACING),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // The slot is always kept, so the labels line up and do not move when the choice does.
                    Box(Modifier.size(SegmentedButtonDefaults.IconSize)) {
                        if (active) SegmentedButtonDefaults.ActiveIcon()
                    }
                    Column(Modifier.weight(1f)) { SegmentText(option, TextAlign.Start) }
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentText(option: SegmentOption<T>, align: TextAlign) {
    Text(option.label, style = MaterialTheme.typography.labelLarge, textAlign = align)
    if (option.subtitle != null) {
        Text(option.subtitle, style = MaterialTheme.typography.labelSmall, textAlign = align)
    }
}

@Composable
private fun stackShape(index: Int, count: Int): Shape {
    val base = MaterialTheme.shapes.large
    val none: CornerSize = ZeroCornerSize
    return when {
        count == 1 -> base
        index == 0 -> base.copy(bottomStart = none, bottomEnd = none)
        index == count - 1 -> base.copy(topStart = none, topEnd = none)
        else -> RectangleShape
    }
}

internal val SEGMENT_PADDING: Dp = 12.dp
private val SEGMENT_VERTICAL_PADDING = 8.dp
private val STACK_PADDING = 16.dp

/** 48 dp stay free for touch: a row in the middle gives one shared outline to the row above and one to the row below. */
private val STACK_ROW_MIN_HEIGHT = 48.dp + SegmentedButtonDefaults.BorderWidth * 2

/** Material's private IconSpacing beside a segment's check mark (SegmentedButton.kt, material3 1.5.0). */
private val SEGMENT_ICON_SPACING = 8.dp

/** What one segment of the row keeps from its label: both paddings, and the check mark's slot when it has one. */
internal fun segmentReservedWidth(horizontalPadding: Dp, showCheck: Boolean): Dp =
    horizontalPadding * 2 + if (showCheck) SegmentedButtonDefaults.IconSize + SEGMENT_ICON_SPACING else 0.dp

/** What a stacked row keeps from its label: both paddings and the check mark's slot. */
internal val STACK_RESERVED_WIDTH: Dp = STACK_PADDING * 2 + SegmentedButtonDefaults.IconSize + SEGMENT_ICON_SPACING

/** The pieces a line break can separate. A no-break space keeps its neighbours together, so it does not split here. */
internal fun segmentWords(label: String): List<String> = label.split(' ', '\n').filter { it.isNotEmpty() }

internal fun TextMeasurer.longestWordPx(label: String, style: TextStyle): Float =
    segmentWords(label).maxOfOrNull { measure(it, style, softWrap = false, maxLines = 1).size.width.toFloat() } ?: 0f

/**
 * Whether segments can share one row. A segmented row gives every button an equal share of [totalWidthPx], so the
 * labels fit only if the widest one plus what its button reserves ([reservedPerItemPx], both sides together) fits in
 * one share. All values are in the same unit. No labels trivially fit; a non-positive width fits nothing.
 */
fun segmentedLabelsFit(labelWidthsPx: List<Float>, totalWidthPx: Float, reservedPerItemPx: Float): Boolean {
    if (labelWidthsPx.isEmpty()) return true
    if (totalWidthPx <= 0f) return false
    val share = totalWidthPx / labelWidthsPx.size
    return labelWidthsPx.all { it + reservedPerItemPx <= share }
}

/**
 * Material 3 1.5.0's SegmentedButton measures its label with the full inner width but draws it after an icon slot
 * (the check mark plus its spacing; half of it when no check shows). A short label never notices. A label that wraps
 * (the Turkish "Persona / Karakter sesleri" at 200%) fills the whole width and so spills past the segment's border by
 * the slot. Measuring the label without the slot keeps it inside, and the row's intrinsic height (equalHeight) still
 * matches, because intrinsics measure through this same modifier.
 */
private fun Modifier.fitBesideSegmentIcon(): Modifier = layout { measurable, constraints ->
    val slot = (SegmentedButtonDefaults.IconSize + SEGMENT_ICON_SPACING).roundToPx()
    val maxWidth = segmentLabelMaxWidth(constraints.maxWidth, slot, constraints.hasBoundedWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = minOf(constraints.minWidth, maxWidth), maxWidth = maxWidth))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** The width a segment label may take once the icon slot is set aside; never negative, unbounded stays unbounded. */
internal fun segmentLabelMaxWidth(maxWidth: Int, slot: Int, bounded: Boolean = true): Int =
    if (bounded) (maxWidth - slot).coerceAtLeast(0) else maxWidth

/**
 * A full-width segmented row as tall as its tallest segment: each segment adds `Modifier.fillMaxHeight()`. Without it
 * a label that wrapped stood taller than its neighbours, so the top border stepped.
 */
private fun Modifier.equalHeight(): Modifier = fillMaxWidth().height(IntrinsicSize.Min)
