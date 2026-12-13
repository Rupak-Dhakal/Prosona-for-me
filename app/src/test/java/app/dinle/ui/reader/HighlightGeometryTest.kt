package app.dinle.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Three lines of 10 characters, each character 10px wide, each line 30px tall. */
private class FakeGeometry(private val visibleEnds: List<Int> = listOf(10, 20, 30)) : LineGeometry {
    override fun lineForOffset(offset: Int): Int = (offset / 10).coerceIn(0, 2)
    override fun lineStart(line: Int): Int = line * 10
    override fun lineVisibleEnd(line: Int): Int = visibleEnds[line]
    override fun lineTop(line: Int): Float = line * 30f
    override fun lineBottom(line: Int): Float = line * 30f + 30f
    override fun lineRight(line: Int): Float = (visibleEnds[line] - line * 10) * 10f
    override fun x(offset: Int): Float = (offset % 10) * 10f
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
