package app.dinle.ui.reader

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import java.text.Bidi
import kotlin.math.max
import kotlin.math.min

/** What highlightRects needs from a text layout; TextLayoutResult in the app, a fake in tests. */
interface LineGeometry {
    fun lineForOffset(offset: Int): Int
    fun lineStart(line: Int): Int
    fun lineVisibleEnd(line: Int): Int   // exclusive; trailing whitespace excluded
    fun lineTop(line: Int): Float
    fun lineBottom(line: Int): Float
    fun lineLeft(line: Int): Float
    fun lineRight(line: Int): Float
    fun x(offset: Int): Float            // caret x before [offset]; only asked on a left-to-right line

    /** Nothing on the line runs right to left, so any range on it is one span between two caret positions. */
    fun isLeftToRight(line: Int): Boolean

    /** The line's paragraph runs right to left: its text ends at the left edge. */
    fun isRtlParagraph(line: Int): Boolean

    /** The line's visible text cut where its bidi level changes, in text order. The chars of one run stand together. */
    fun runs(line: Int): List<BidiRun>

    /** Where the chars [start, end) of one run stand on screen, or null when they have no width. */
    fun span(start: Int, end: Int): ClosedFloatingPointRange<Float>?
}

/** Chars [start, end) of one bidi [level]: odd runs right to left; 0 is a left-to-right and 1 a right-to-left paragraph's own. */
data class BidiRun(val start: Int, val end: Int, val level: Int)

data class HighlightRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Edges this close (px) are one span: neighbours share an edge up to float rounding. */
private const val JOIN_GAP_PX = 1f

/**
 * The rects of [range] (inclusive) on every line it touches, clipped to the line's visible text, widened by [padX] on
 * each side and inset by [insetY] top and bottom. A left-to-right line gives one rect. A line with right-to-left text
 * gives one per visually connected piece, left to right: a sentence that is one run of text can be two separate pieces
 * on screen when the line mixes directions. A line where the clipped span is empty gets no rect.
 */
fun highlightRects(range: IntRange, g: LineGeometry, padX: Float, insetY: Float): List<HighlightRect> {
    if (range.isEmpty() || range.first < 0) return emptyList()
    val firstLine = g.lineForOffset(range.first)
    val lastLine = g.lineForOffset(range.last)
    val rects = ArrayList<HighlightRect>(lastLine - firstLine + 1)
    for (l in firstLine..lastLine) {
        val visibleEnd = g.lineVisibleEnd(l)
        val s = max(range.first, g.lineStart(l))
        val e = min(range.last + 1, visibleEnd)
        if (e <= s) continue
        val top = g.lineTop(l) + insetY
        val bottom = g.lineBottom(l) - insetY
        if (g.isLeftToRight(l)) {
            val right = if (e == visibleEnd) g.lineRight(l) else g.x(e)
            rects += HighlightRect(g.x(s) - padX, top, right + padX, bottom)
        } else {
            visualSpans(g, l, s, e).forEach { rects += HighlightRect(it.start - padX, top, it.endInclusive + padX, bottom) }
        }
    }
    return rects
}

/**
 * Where the chars [s, e) of [line] stand on screen: one span per bidi run, joined where they touch, left to right.
 * Level by level and not char by char: Compose's char boxes are wrong where a number follows a right-to-left word in a
 * left-to-right paragraph (level 2 inside 1 inside 0), and two neighbours in the text of the same direction but of
 * different levels do not stand side by side.
 */
private fun visualSpans(g: LineGeometry, line: Int, s: Int, e: Int): List<ClosedFloatingPointRange<Float>> {
    val rtl = g.isRtlParagraph(line)
    val pieces = g.runs(line).mapNotNull { run ->
        val from = max(s, run.start)
        val to = min(e, run.end)
        val span = (if (to > from) g.span(from, to) else null) ?: return@mapNotNull null
        // As on a left-to-right line, a range that reaches the line's end reaches its edge: a hyphen drawn there belongs
        // to no char. Only text at the paragraph's own level ends there; a deeper run is moved elsewhere.
        when {
            to != g.lineVisibleEnd(line) || run.level != (if (rtl) 1 else 0) -> span
            rtl -> min(span.start, g.lineLeft(line))..span.endInclusive
            else -> span.start..max(span.endInclusive, g.lineRight(line))
        }
    }
    val joined = ArrayList<ClosedFloatingPointRange<Float>>()
    for (piece in pieces.sortedBy { it.start }) {
        val last = joined.lastOrNull()
        if (last != null && piece.start <= last.endInclusive + JOIN_GAP_PX) {
            joined[joined.lastIndex] = last.start..max(last.endInclusive, piece.endInclusive)
        } else {
            joined += piece
        }
    }
    return joined
}

/**
 * The app's [LineGeometry]: a block Text's layout [result]. Kept as long as the layout, so a line's bidi runs are
 * worked out once and not on every frame of a fading highlight.
 */
class TextLayoutGeometry(val result: TextLayoutResult) : LineGeometry {
    private val text: String = result.layoutInput.text.text

    /** False for all text without a right-to-left letter, which then never runs the bidi algorithm. */
    private val mayReorder: Boolean by lazy(LazyThreadSafetyMode.NONE) { Bidi.requiresBidi(text.toCharArray(), 0, text.length) }
    private val runs = HashMap<Int, List<BidiRun>>()

    override fun lineForOffset(offset: Int): Int = result.getLineForOffset(offset)
    override fun lineStart(line: Int): Int = result.getLineStart(line)
    override fun lineVisibleEnd(line: Int): Int = result.getLineEnd(line, visibleEnd = true)
    override fun lineTop(line: Int): Float = result.getLineTop(line)
    override fun lineBottom(line: Int): Float = result.getLineBottom(line)
    override fun lineLeft(line: Int): Float = result.getLineLeft(line)
    override fun lineRight(line: Int): Float = result.getLineRight(line)
    override fun x(offset: Int): Float = result.getHorizontalPosition(offset, usePrimaryDirection = true)

    override fun isRtlParagraph(line: Int): Boolean =
        result.getParagraphDirection(lineStart(line)) == ResolvedTextDirection.Rtl

    override fun isLeftToRight(line: Int): Boolean =
        !isRtlParagraph(line) && (!mayReorder || runs(line).all { it.level == 0 })

    override fun runs(line: Int): List<BidiRun> = runs.getOrPut(line) {
        val start = lineStart(line)
        val end = lineVisibleEnd(line)
        if (end <= start) return@getOrPut emptyList()
        // Levels belong to the paragraph, not to the line: a verse's '\n' starts a new one, a wrapped line does not.
        val paragraphStart = text.lastIndexOf('\n', start - 1) + 1
        val paragraphEnd = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val base = if (isRtlParagraph(line)) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT
        val bidi = Bidi(text.substring(paragraphStart, paragraphEnd), base)
        (0 until bidi.runCount).mapNotNull { i ->
            val from = max(start, paragraphStart + bidi.getRunStart(i))
            val to = min(end, paragraphStart + bidi.getRunLimit(i))
            if (to > from) BidiRun(from, to, bidi.getRunLevel(i)) else null
        }
    }

    /** From the platform's own selection shape, which is one rectangle for a range inside one run. */
    override fun span(start: Int, end: Int): ClosedFloatingPointRange<Float>? {
        val line = lineForOffset(start)
        var shape = result.getPathForRange(start, end)
        if (end == result.getLineEnd(line)) {
            // A selection up to a line's break also takes the empty rest of the line, beyond the text: cut that off.
            val textArea = Path().apply { addRect(Rect(lineLeft(line), lineTop(line), lineRight(line), lineBottom(line))) }
            shape = Path.combine(PathOperation.Intersect, shape, textArea)
        }
        val bounds = shape.getBounds()
        return if (bounds.width > 0f) bounds.left..bounds.right else null
    }
}
