package app.dinle.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.reader.paging.PageRowPart
import app.dinle.ui.reader.paging.PagerOverlayLayout
import app.dinle.ui.reader.paging.ScrubberGeometry
import app.dinle.ui.reader.paging.scrubberFraction
import app.dinle.ui.reader.paging.scrubberPage
import app.dinle.ui.theme.TABULAR_NUMS
import kotlin.math.roundToInt

private val THUMB_SIZE = 10.dp
private val TRACK_HEIGHT = 2.dp
private val BUBBLE_GAP = 8.dp

/** Where the scrubber's box sits in the window, so the drag bubble can be kept on screen. */
private data class ScrubberPlacement(val leftInRootPx: Int = 0, val widthPx: Int = 0, val rootWidthPx: Int = 0)

/**
 * v1.4 rc3 §14.3: the HORIZONTAL page scrubber, the flexible centre of the compact page row. The caller composes it
 * only while the chrome shows, so hidden means no touches and no TalkBack node. [currentPage] and the value passed
 * to [onJump] are 0-based slice indices.
 *
 * v1.4.0 polish: the 2 dp track and the 10 dp thumb are drawn in one [Canvas] on one centre line
 * ([ScrubberGeometry.centreY]), filling the 48 dp touch height. material3's `Slider` measured and placed its track
 * and thumb slots separately, and on hardware the thumb sat visibly off the line. The semantics stay a slider's:
 * TalkBack reads a seek bar (description, `Page X of Y`) and moves one page per swipe; arrow keys do the same.
 *
 * It moves through pages, not time, so it runs in the book's reading direction like the pages above it (the audio bars
 * are `MediaDirection`): in a right-to-left book page 1 is at the right end.
 *
 * The thumb follows the finger with a `Page X of Y` bubble, but the pager stays put until release: scrolling the
 * pager per drag step would re-render pages the reader only passes through.
 */
@Composable
fun PageScrubber(currentPage: Int, pageCount: Int, onJump: (Int) -> Unit, modifier: Modifier = Modifier) {
    // The finger's fraction while a drag is on; otherwise the thumb shows the page on screen (swipe, voice, dialog).
    var dragFraction by remember(pageCount) { mutableStateOf<Float?>(null) }
    val shown = dragFraction ?: scrubberFraction(currentPage, pageCount)
    val target = scrubberPage(shown, pageCount)
    val pageOf = stringResource(R.string.reader_page_of, target + 1, pageCount)
    val description = stringResource(R.string.cd_page_scrubber)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val thumbPx = with(LocalDensity.current) { THUMB_SIZE.toPx() }
    val trackPx = with(LocalDensity.current) { TRACK_HEIGHT.toPx() }
    val inactive = PageRowPart.TRACK_INACTIVE.color()
    val active = PageRowPart.TRACK_ACTIVE.color()
    val thumbColor = PageRowPart.THUMB.color()
    val page by rememberUpdatedState(currentPage)
    val jump by rememberUpdatedState(onJump)
    // A release, a TalkBack adjustment or an arrow key: jump to the page under [fraction], if it is another one.
    val commit = { fraction: Float ->
        dragFraction = null
        val to = scrubberPage(fraction, pageCount)
        if (to != page) jump(to)
    }
    var placement by remember { mutableStateOf(ScrubberPlacement()) }
    // TopCenter: the bubble reports no size, so its origin is the box's top centre in both layout directions.
    Box(
        modifier
            .fillMaxWidth()
            .height(PagerOverlayLayout.ROW_TOUCH_DP.dp)
            .onGloballyPositioned {
                placement = ScrubberPlacement(
                    leftInRootPx = it.positionInRoot().x.roundToInt(),
                    widthPx = it.size.width,
                    rootWidthPx = it.findRootCoordinates().size.width,
                )
            }
            .pointerInput(pageCount, rtl, thumbPx) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val width = size.width.toFloat()
                    // Like a slider, the press itself moves the thumb under the finger.
                    dragFraction = ScrubberGeometry.fractionAt(down.position.x, width, thumbPx, rtl)
                    val released = drag(down.id) { change ->
                        dragFraction = ScrubberGeometry.fractionAt(change.position.x, width, thumbPx, rtl)
                        change.consume()
                    }
                    val last = dragFraction
                    // A cancelled gesture puts the thumb back on the shown page and jumps nowhere.
                    if (released && last != null) commit(last) else dragFraction = null
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = when (event.key) {
                    Key.DirectionRight -> if (rtl) -1 else 1
                    Key.DirectionLeft -> if (rtl) 1 else -1
                    else -> return@onKeyEvent false
                }
                commit(scrubberFraction((page + step).coerceIn(0, pageCount - 1), pageCount))
                true
            }
            .focusable()
            .semantics {
                contentDescription = description
                stateDescription = pageOf
                // One step per page between the ends, so TalkBack's adjust moves exactly one page.
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f, steps = (pageCount - 2).coerceAtLeast(0))
                setProgress { value ->
                    commit(value)
                    true
                }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val y = ScrubberGeometry.centreY(size.height)
            val (start, end) = ScrubberGeometry.trackSpan(size.width, thumbPx)
            drawLine(inactive, Offset(start, y), Offset(end, y), trackPx, StrokeCap.Round)
            val (from, to) = ScrubberGeometry.activeSpan(shown, size.width, thumbPx, rtl)
            if (to > from) drawLine(active, Offset(from, y), Offset(to, y), trackPx, StrokeCap.Round)
            drawCircle(thumbColor, radius = thumbPx / 2f, center = Offset(ScrubberGeometry.thumbCentreX(shown, size.width, thumbPx, rtl), y))
        }
        if (dragFraction != null) {
            DragBubble(pageOf, shown, placement)
        }
    }
}

/**
 * `Page 84 of 158` above the thumb while dragging, kept inside the window. Drawn over the page text like a tooltip,
 * without taking layout space, so the row keeps its height. TalkBack hears the same text through the slider's state
 * description, so the bubble itself is not a node.
 */
@Composable
private fun DragBubble(text: String, fraction: Float, placement: ScrubberPlacement) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val position = if (rtl) 1f - fraction else fraction
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = PageRowPart.DRAG_BUBBLE.color(),
        contentColor = PageRowPart.DRAG_BUBBLE_TEXT.color(),
        modifier = Modifier
            .clearAndSetSemantics { }
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val thumb = with(density) { THUMB_SIZE.roundToPx() }
                // Absolute window x (mirrored above for right-to-left), clamped to the window, then made box-local.
                val xInRoot = PagerOverlayLayout.scrubberLabelX(
                    position, placement.leftInRootPx, placement.widthPx, thumb, placeable.width, placement.rootWidthPx,
                )
                val boxHeight = with(density) { PagerOverlayLayout.ROW_TOUCH_DP.dp.roundToPx() }
                val bottom = boxHeight / 2 - thumb / 2 - with(density) { BUBBLE_GAP.roundToPx() }
                // The origin is the box's top centre (no size reported); `place`, not placeRelative: x is absolute.
                layout(0, 0) {
                    placeable.place(xInRoot - placement.leftInRootPx - placement.widthPx / 2, bottom - placeable.height)
                }
            },
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
