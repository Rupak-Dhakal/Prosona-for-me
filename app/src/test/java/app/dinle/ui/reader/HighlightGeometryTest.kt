package app.dinle.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Bidi

/** Left to right: three lines of 10 characters, each character 10px wide, each line 30px tall. */
private class FakeGeometry(private val visibleEnds: List<Int> = listOf(10, 20, 30)) : LineGeometry {
    override fun lineForOffset(offset: Int): Int = (offset / 10).coerceIn(0, 2)
    override fun lineStart(line: Int): Int = line * 10
    override fun lineVisibleEnd(line: Int): Int = visibleEnds[line]
    override fun lineTop(line: Int): Float = line * 30f
    override fun lineBottom(line: Int): Float = line * 30f + 30f
    override fun lineLeft(line: Int): Float = 0f
    override fun lineRight(line: Int): Float = (visibleEnds[line] - line * 10) * 10f
    override fun x(offset: Int): Float = (offset % 10) * 10f
    override fun isLeftToRight(line: Int): Boolean = true
    override fun isRtlParagraph(line: Int): Boolean = false
    // An LTR line keeps the exact v1.0 arithmetic: caret positions and the line's edge, never bidi runs.
    override fun runs(line: Int): List<BidiRun> = error("not asked on a left-to-right line")
    override fun span(start: Int, end: Int) = error("not asked on a left-to-right line")
}

class HighlightGeometryTest {
    private val g = FakeGeometry()

    @Test fun rangeInsideOneLine() {
        assertEquals(listOf(HighlightRect(20f, 0f, 60f, 30f)), highlightRects(2..5, g, 0f, 0f))
    }

    @Test fun rangeAcrossThreeLines() {
        val rects = highlightRects(5..24, g, 0f, 0f)
        assertEquals(3, rects.size)
        assertEquals(HighlightRect(50f, 0f, 100f, 30f), rects[0])  // from x(s) to the line's right edge
        assertEquals(HighlightRect(0f, 30f, 100f, 60f), rects[1])  // the whole middle line
        assertEquals(HighlightRect(0f, 60f, 50f, 90f), rects[2])   // ends at x(e)
    }

    @Test fun rangeEndingAtAVisibleEndMakesNoRectOnTheNextLine() {
        // Line 0's visible end is 8 (two trailing spaces); the range runs to offset 9, which is still line 0.
        val geometry = FakeGeometry(listOf(8, 20, 30))
        assertEquals(listOf(HighlightRect(30f, 0f, 80f, 30f)), highlightRects(3..9, geometry, 0f, 0f))
        assertEquals(listOf(HighlightRect(0f, 30f, 100f, 60f)), highlightRects(10..19, g, 0f, 0f))
    }

    @Test fun aSentenceOverAVerseLineBreakIsHighlightedOnBothLinesButNotOnTheBreak() {
        // v1.5.3 "cold,\nAnd I am": line 0 is 9 chars then the '\n' at 9 (not visible), line 1 starts at 10.
        val verse = FakeGeometry(listOf(9, 20, 30))
        assertEquals(
            listOf(HighlightRect(0f, 0f, 90f, 30f), HighlightRect(0f, 30f, 90f, 60f)),
            highlightRects(0..18, verse, 0f, 0f),
        )
    }

    @Test fun emptyRangeGivesNoRects() {
        assertTrue(highlightRects(IntRange.EMPTY, g, 2f, 1f).isEmpty())
        assertTrue(highlightRects(5..4, g, 2f, 1f).isEmpty())
    }

    @Test fun paddingAndInsetAreApplied() {
        assertEquals(listOf(HighlightRect(18f, 1f, 62f, 29f)), highlightRects(2..5, g, padX = 2f, insetY = 1f))
    }
}

/**
 * Lines of 10 px chars in a [width] px box, put in screen order by the real Unicode bidi algorithm: an [rtl] paragraph
 * is aligned right. [hyphen] is what a line draws past its last char, as Android does for a broken word.
 */
private class BidiGeometry(
    private val lines: List<String>,
    private val rtl: Boolean,
    private val width: Float = 200f,
    private val hyphen: Float = 0f,
) : LineGeometry {
    private val starts = lines.runningFold(0) { at, line -> at + line.length }

    private fun bidi(line: Int) =
        Bidi(lines[line].trimEnd(), if (rtl) Bidi.DIRECTION_RIGHT_TO_LEFT else Bidi.DIRECTION_LEFT_TO_RIGHT)

    /** Text index → screen column of its char. */
    private fun columns(line: Int): IntArray {
        val levels = bidi(line).let { bidi -> ByteArray(bidi.length) { bidi.getLevelAt(it).toByte() } }
        val order = Array<Any>(levels.size) { it }
        Bidi.reorderVisually(levels, 0, order, 0, levels.size)
        return IntArray(levels.size).also { columns -> order.forEachIndexed { column, i -> columns[i as Int] = column } }
    }
    private fun textWidth(line: Int) = lines[line].trimEnd().length * 10f
    private fun origin(line: Int) = if (rtl) width - textWidth(line) else 0f

    override fun lineForOffset(offset: Int): Int = (starts.indexOfLast { it <= offset }).coerceIn(lines.indices)
    override fun lineStart(line: Int): Int = starts[line]
    override fun lineVisibleEnd(line: Int): Int = starts[line] + lines[line].trimEnd().length
    override fun lineTop(line: Int): Float = line * 30f
    override fun lineBottom(line: Int): Float = line * 30f + 30f
    override fun lineLeft(line: Int): Float = if (rtl) origin(line) - hyphen else 0f
    override fun lineRight(line: Int): Float = if (rtl) width else textWidth(line) + hyphen
    override fun x(offset: Int): Float = (offset - starts[lineForOffset(offset)]) * 10f
    override fun isLeftToRight(line: Int): Boolean = !rtl && !Bidi.requiresBidi(lines[line].toCharArray(), 0, lines[line].length)
    override fun isRtlParagraph(line: Int): Boolean = rtl
    override fun runs(line: Int): List<BidiRun> = bidi(line).let { bidi ->
        (0 until bidi.runCount).map { BidiRun(starts[line] + bidi.getRunStart(it), starts[line] + bidi.getRunLimit(it), bidi.getRunLevel(it)) }
    }
    override fun span(start: Int, end: Int): ClosedFloatingPointRange<Float> {
        val line = lineForOffset(start)
        val columns = columns(line).slice(start - starts[line] until end - starts[line])
        check(columns.max() - columns.min() == columns.size - 1) { "[$start, $end) is not one run" }
        return origin(line) + columns.min() * 10f..origin(line) + columns.max() * 10f + 10f
    }
}

/** Hebrew letters stand in for any right-to-left script: one char, one box, no joining to think about. */
class HighlightGeometryBidiTest {
    private fun spans(range: IntRange, g: LineGeometry) = highlightRects(range, g, 0f, 0f).map { Triple(it.left, it.right, it.top) }

    @Test fun aRightToLeftSentenceIsMeasuredFromTheRightEdge() {
        val g = BidiGeometry(listOf("אבגד הוזח"), rtl = true)
        assertEquals(listOf(Triple(160f, 200f, 0f)), spans(0..3, g)) // the first word, at the right edge
        assertEquals(listOf(Triple(110f, 150f, 0f)), spans(5..8, g)) // the second, to its left
        assertEquals(listOf(Triple(110f, 200f, 0f)), spans(0..8, g))
    }

    @Test fun aRightToLeftSentenceOverThreeLines() {
        // Line 0 ends in a space, which is not visible: its highlight stops at the text's left edge.
        val g = BidiGeometry(listOf("אבגד הוז ", "חטיכלמנסע ", "פצק רשת"), rtl = true)
        assertEquals(
            listOf(Triple(120f, 150f, 0f), Triple(110f, 200f, 30f), Triple(170f, 200f, 60f)),
            spans(5..21, g),
        )
    }

    @Test fun everyRectHasItsEdgesInOrder() {
        val g = BidiGeometry(listOf("אבג abc 123 דהו ", "xyz זחט 45"), rtl = true)
        for (from in 0..25) for (to in from..25) {
            val rects = highlightRects(from..to, g, 2f, 1f)
            assertTrue("$from..$to", rects.all { it.right > it.left && it.bottom > it.top })
        }
    }

    @Test fun anEnglishNameInsideARightToLeftSentence() {
        // Screen: "הד abc בא": the paragraph runs from the right, the name inside it from the left.
        val g = BidiGeometry(listOf("אב abc דה"), rtl = true)
        assertEquals(listOf(Triple(110f, 200f, 0f)), spans(0..8, g))
        assertEquals(listOf(Triple(140f, 170f, 0f)), spans(3..5, g))
        // "אב ab": the letters a and b are not next to the space before them; the unselected c lies between.
        assertEquals(listOf(Triple(140f, 160f, 0f), Triple(170f, 200f, 0f)), spans(0..4, g))
    }

    @Test fun aHebrewNameInsideAnEnglishSentence() {
        // Screen: "ab גבא cd".
        val g = BidiGeometry(listOf("ab אבג cd"), rtl = false)
        assertEquals(listOf(Triple(0f, 90f, 0f)), spans(0..8, g))
        assertEquals(listOf(Triple(30f, 60f, 0f)), spans(3..5, g))
        assertEquals(listOf(Triple(0f, 30f, 0f), Triple(50f, 60f, 0f)), spans(0..3, g)) // "ab א": א is the rightmost of three
    }

    @Test fun aNumberAfterRightToLeftTextStaysWhereItIsDrawn() {
        // Screen: "ab 123 גבא": the number is left of the letters it follows, although all of it runs left to right.
        val g = BidiGeometry(listOf("ab אבג 123"), rtl = false, hyphen = 7f)
        assertEquals(listOf(Triple(30f, 60f, 0f)), spans(7..9, g)) // the range ends the line but not at its right edge
        assertEquals(listOf(Triple(0f, 100f, 0f)), spans(0..9, g))
    }

    @Test fun aRangeToTheLinesEndCoversTheHyphenDrawnThere() {
        val rtl = BidiGeometry(listOf("אבגד"), rtl = true, hyphen = 7f)
        assertEquals(listOf(Triple(153f, 200f, 0f)), spans(0..3, rtl))
        assertEquals(listOf(Triple(170f, 200f, 0f)), spans(0..2, rtl))
        val mixed = BidiGeometry(listOf("אב abc"), rtl = false, hyphen = 7f)
        assertEquals(listOf(Triple(30f, 67f, 0f)), spans(3..5, mixed))
    }

    @Test fun paddingWidensEveryPieceOnBothSides() {
        val g = BidiGeometry(listOf("ab אבג cd"), rtl = false)
        assertEquals(
            listOf(HighlightRect(-2f, 1f, 32f, 29f), HighlightRect(48f, 1f, 62f, 29f)),
            highlightRects(0..3, g, padX = 2f, insetY = 1f),
        )
    }

    @Test fun aRunWithoutWidthAddsNothing() {
        val marksOnly = object : LineGeometry by BidiGeometry(listOf("אבג"), rtl = true) {
            override fun span(start: Int, end: Int): ClosedFloatingPointRange<Float>? = null
        }
        assertEquals(emptyList<Any>(), spans(0..1, marksOnly))
    }
}
