package app.dinle.ui.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.BlockKind
import app.dinle.ui.theme.DurationShort
import app.dinle.ui.theme.LocalReaderColors

/**
 * Ranges inside one block, in block-local offsets: the audible segment, the paused one, the tap anchor, and (v1.2) the
 * sentences saved as a bookmark or quote, marked in the margin.
 */
data class BlockMarks(
    val playing: IntRange? = null,
    val spoken: IntRange? = null,
    val selected: IntRange? = null,
    val saved: List<IntRange> = emptyList(),
) {
    companion object {
        val NONE: BlockMarks = BlockMarks()
    }
}

private val HIGHLIGHT_PAD_X = 2.dp
private val HIGHLIGHT_INSET_Y = 1.dp
private val HIGHLIGHT_RADIUS = 4.dp
private val UNDERLINE_HEIGHT = 1.5.dp
private val UNDERLINE_GAP = 2.dp

/** The quote's rule at the block's start edge. */
private val QUOTE_BAR_WIDTH = 2.dp

/** v1.2 saved-sentence mark: a thin ember bar in the 24dp text margin, outside the text, so nothing reflows. */
private val SAVED_BAR_WIDTH = 2.dp
private val SAVED_BAR_GAP = 10.dp

/**
 * The left x of a [barWidth] px bar at the start edge of a box [width] px wide, its outer edge [outset] px outside it:
 * the left edge of a left-to-right book, the right edge of a right-to-left one.
 */
internal fun startBarX(width: Float, barWidth: Float, outset: Float, direction: LayoutDirection): Float =
    if (direction == LayoutDirection.Rtl) width + outset - barWidth else 0f - outset

/**
 * One block of chapter text. Its `Text` starts at the item's top edge (no vertical padding), so a
 * LazyList scroll offset into the item equals a y coordinate in [onLayout]'s TextLayoutResult.
 * Highlights are drawn behind the plain text from its layout (spec §10.2.4), so styling never reflows a line.
 * The start edge (quote bar, saved mark, bullet) is the layout direction's, which on the reader canvas is the book's.
 */
@Composable
fun ReaderBlock(
    text: String,
    kind: BlockKind,
    marks: BlockMarks,
    bookStyle: TextStyle,
    onLayout: (TextLayoutResult) -> Unit,
    onTap: (localOffset: Int) -> Unit,
    /** v1.2: long-press on a sentence (opens its actions); TalkBack gets it as a custom action on the block's first one. */
    onLongPress: (localOffset: Int) -> Unit = {},
    /**
     * v1.4 HORIZONTAL: false leaves taps and long-presses to the page's single gesture detector (a press there is a
     * page turn, a chrome toggle or a long-press, never a sentence tap). The TalkBack custom action stays.
     */
    gesturesEnabled: Boolean = true,
    /** v1.4: false for a LIST_ITEM fragment that continues on a new page; its 20 dp bullet column stays empty. */
    showBullet: Boolean = true,
    /** v1.4 HORIZONTAL: where the block's Text sits, so the page can hit-test a long-press against [onLayout]'s result. */
    onTextPositioned: ((LayoutCoordinates) -> Unit)? = null,
) {
    // Shared with the paginator's measurer (spec §3.2), so pages are measured with the style they are drawn with.
    val style = remember(kind, bookStyle) { readerBlockStyle(kind, bookStyle) }
    var geometry by remember { mutableStateOf<TextLayoutGeometry?>(null) }
    val colors = LocalReaderColors.current
    val savedBar = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val longPress by rememberUpdatedState(onLongPress)
    val actionsLabel = stringResource(R.string.sentence_sheet_title)

    // The previous playing range fades out over 150 ms; a new one is drawn at full alpha in the frame it arrives.
    // Tracked during composition (not in an effect) so the old rect is still drawn in that same frame.
    val fadeTracker = remember { FadeTracker() }
    fadeTracker.update(marks.playing)
    val fade = remember(marks.playing) { Animatable(1f) }
    LaunchedEffect(fade) {
        if (fadeTracker.fading != null) fade.animateTo(0f, tween(DurationShort))
    }

    var textModifier = Modifier.fillMaxWidth()
    if (gesturesEnabled) {
        textModifier = textModifier.pointerInput(text) {
            detectTapGestures(
                onLongPress = { pos ->
                    geometry?.result?.let {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        longPress(it.getOffsetForPosition(pos))
                    }
                },
                onTap = { pos -> geometry?.result?.let { onTap(it.getOffsetForPosition(pos)) } },
            )
        }
    }
    if (onTextPositioned != null) textModifier = textModifier.onGloballyPositioned(onTextPositioned)
    textModifier = textModifier
        .semantics { customActions = listOf(CustomAccessibilityAction(actionsLabel) { longPress(0); true }) }
        .drawBehind {
            val g = geometry ?: return@drawBehind
            val l = g.result
            val padX = with(density) { HIGHLIGHT_PAD_X.toPx() }
            val insetY = with(density) { HIGHLIGHT_INSET_Y.toPx() }
            val radius = CornerRadius(with(density) { HIGHLIGHT_RADIUS.toPx() })
            fun rects(range: IntRange?, color: Color) = range?.let { r ->
                highlightRects(r.clampTo(l), g, padX, insetY).forEach { drawHighlight(it, color, radius) }
            }
            marks.saved.forEach { r ->
                val c = r.clampTo(l)
                if (c.isEmpty()) return@forEach
                val top = l.getLineTop(l.getLineForOffset(c.first))
                val bottom = l.getLineBottom(l.getLineForOffset(c.last))
                val width = with(density) { SAVED_BAR_WIDTH.toPx() }
                val x = startBarX(size.width, width, with(density) { SAVED_BAR_GAP.toPx() }, layoutDirection)
                drawRect(savedBar, Offset(x, top), Size(width, bottom - top))
            }
            rects(marks.selected, colors.highlightSelected)
            rects(marks.playing, colors.highlightPlaying)
            fadeTracker.fading?.let { rects(it, colors.highlightPlaying.copy(alpha = colors.highlightPlaying.alpha * fade.value)) }
            marks.spoken?.let { r ->
                val height = with(density) { UNDERLINE_HEIGHT.toPx() }
                val gap = with(density) { UNDERLINE_GAP.toPx() }
                highlightRects(r.clampTo(l), g, 0f, 0f).forEach { rect ->
                    val line = l.getLineForVerticalPosition((rect.top + rect.bottom) / 2f)
                    val top = l.getLineBaseline(line) + gap
                    drawRect(colors.spokenUnderline, Offset(rect.left, top), Size(rect.right - rect.left, height))
                }
            }
        }
    if (kind == BlockKind.HEADING) textModifier = textModifier.semantics { heading() }

    val quoteBar = colors.quoteBar
    // Decorations (bullet, quote bar) stay outside the block Text, so offsets and highlights cover the text only.
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (kind == BlockKind.QUOTE) {
                    Modifier.drawBehind {
                        val width = QUOTE_BAR_WIDTH.toPx()
                        drawRect(quoteBar, Offset(startBarX(size.width, width, 0f, layoutDirection), 0f), Size(width, size.height))
                    }.padding(start = 20.dp)
                } else {
                    Modifier
                },
            )
            // HEADING: a quarter line of space below, inside the item, so the text still starts at its top edge.
            .then(if (kind == BlockKind.HEADING) Modifier.padding(bottom = with(density) { (style.lineHeight * 0.25f).toDp() }) else Modifier),
    ) {
        if (kind == BlockKind.LIST_ITEM) {
            if (showBullet) {
                Text("•", style = bookStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(20.dp))
            } else {
                Spacer(Modifier.width(20.dp))
            }
        }
        Text(
            text,
            style = style,
            modifier = textModifier,
            onTextLayout = {
                geometry = TextLayoutGeometry(it)
                onLayout(it)
            },
        )
    }
}

/** The playing range now and the one it replaced (fading out). Plain fields: read at draw time, not observed. */
private class FadeTracker {
    private var current: IntRange? = null
    var fading: IntRange? = null
        private set

    fun update(playing: IntRange?) {
        if (playing == current) return
        fading = current
        current = playing
    }
}

/** A mark can outlive a relayout by a frame; never ask the layout for offsets past its text. */
private fun IntRange.clampTo(layout: TextLayoutResult): IntRange {
    val len = layout.layoutInput.text.length
    if (len == 0) return IntRange.EMPTY
    return first.coerceIn(0, len - 1)..last.coerceIn(0, len - 1)
}

private fun DrawScope.drawHighlight(r: HighlightRect, color: Color, radius: CornerRadius) {
    drawRoundRect(color, Offset(r.left, r.top), Size(r.right - r.left, r.bottom - r.top), radius)
}
