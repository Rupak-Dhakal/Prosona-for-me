package app.dinle.ui.reader.paging

import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * A fixed grid: every char is [charWidthPx] wide, every line [lineHeightPx] tall (HEADING lines
 * [headingLineHeightPx]). Lines break greedily after a space (the space hangs at the line end); a word longer than a
 * line is cut at the line width; a '\n' always breaks. Counts calls and measured chars so tests can check the
 * paginator's cost.
 */
open class FakeMeasurer(
    private val charWidthPx: Int = 10,
    private val lineHeightPx: Float = 20f,
    private val headingLineHeightPx: Float = lineHeightPx,
) : BlockMeasurer {
    var calls: Int = 0
        private set
    var measuredChars: Long = 0
        private set

    override fun measure(text: String, kind: BlockKind, maxWidthPx: Int): MeasuredText {
        calls++
        measuredChars += text.length
        val lh = if (kind == BlockKind.HEADING) headingLineHeightPx else lineHeightPx
        return FakeMeasured(lineStarts(text, (maxWidthPx / charWidthPx).coerceAtLeast(1)), lh, extraHeight(text))
    }

    /** Extra px added below the last line; lets a subclass make substrings break differently. */
    protected open fun extraHeight(text: String): Float = 0f

    /**
     * A '\n' ends its line and the next line starts after it, so a trailing '\n' opens an empty last line (as a
     * Compose layout does); each hard line wraps on its own.
     */
    private fun lineStarts(text: String, charsPerLine: Int): IntArray {
        val starts = ArrayList<Int>()
        var from = 0
        while (true) {
            val newline = text.indexOf('\n', from)
            wrap(text, from, if (newline < 0) text.length else newline, charsPerLine, starts)
            if (newline < 0) break
            from = newline + 1
        }
        return starts.toIntArray()
    }

    private fun wrap(text: String, from: Int, end: Int, charsPerLine: Int, starts: MutableList<Int>) {
        starts += from
        var pos = from
        // Trailing spaces hang past the line end (as in a real layout), so they never open an empty last line.
        var visibleEnd = end
        while (visibleEnd > from && text[visibleEnd - 1] == ' ') visibleEnd--
        while (visibleEnd - pos > charsPerLine) {
            val space = text.lastIndexOf(' ', pos + charsPerLine)
            pos = if (space > pos) space + 1 else pos + charsPerLine
            starts += pos
        }
    }
}

class FakeMeasured(private val starts: IntArray, private val lineHeight: Float, private val extra: Float = 0f) : MeasuredText {
    override val lineCount: Int get() = starts.size
    override val height: Float get() = starts.size * lineHeight + extra
    override fun lineStart(line: Int): Int = starts[line]
    override fun lineBottom(line: Int): Float = (line + 1) * lineHeight
}

/** Blocks joined by [separator], with [prefix] before the first and [suffix] after the last (all outside blocks). */
fun chapterOf(
    vararg blocks: Pair<BlockKind, String>,
    prefix: String = "",
    separator: String = "\n",
    suffix: String = "",
): ChapterText {
    val sb = StringBuilder(prefix)
    val out = ArrayList<Block>()
    blocks.forEachIndexed { i, (kind, s) ->
        if (i > 0) sb.append(separator)
        out += Block(i, kind, sb.length, sb.length + s.length)
        sb.append(s)
    }
    sb.append(suffix)
    return ChapterText(chapterIndex = 0, text = sb.toString(), blocks = out, segments = emptyList())
}

/** [n] words "abcd" separated by single spaces: at 10 chars per line, two words (10 chars) per line. */
fun words(n: Int, last: String = ""): String = List(n) { "abcd" }.joinToString(" ") + last

/** Slices cover [0, text.length) in order, with no gap or overlap, and are non-empty (unless the text is empty). */
fun assertCovers(slices: List<PageSlice>, chapter: ChapterText) {
    val len = chapter.text.length
    assertTrue("at least one page", slices.isNotEmpty())
    assertEquals("starts at 0", 0, slices.first().startCharOffset)
    assertEquals("ends at the text end", len, slices.last().endCharOffset)
    if (len == 0) {
        assertEquals(listOf(PageSlice(0, 0)), slices)
        return
    }
    slices.forEachIndexed { i, s ->
        assertTrue("slice $i non-empty: $s", s.endCharOffset > s.startCharOffset)
        if (i > 0) assertEquals("slice $i continues slice ${i - 1}", slices[i - 1].endCharOffset, s.startCharOffset)
    }
}

/**
 * Every page, drawn as `ReaderBlock`s of its fragments measured alone, fits the page height. The one allowed
 * exception is a page holding a single line (a line taller than the page gets a page of its own).
 */
fun assertPagesFit(slices: List<PageSlice>, chapter: ChapterText, geometry: PageGeometry, measurer: BlockMeasurer) {
    slices.forEachIndexed { page, slice ->
        val fragments = pageFragments(chapter, slice)
        var y = 0f
        var lines = 0
        fragments.forEachIndexed { i, f ->
            val kind = chapter.blocks[f.blockIndex].kind
            if (i > 0) y += geometry.blockGapPx
            val m = measurer.measure(chapter.text.substring(f.start, f.end), kind, geometry.textWidthFor(kind))
            y += m.height + geometry.extraBottomFor(kind)
            lines += m.lineCount
        }
        assertTrue(
            "page $page ($slice) is ${y}px for ${geometry.capacityOf(page)}px",
            y <= geometry.capacityOf(page) || lines == 1,
        )
    }
}

/** Paginates and applies the coverage and fit invariants. */
fun paginateChecked(chapter: ChapterText, geometry: PageGeometry, measurer: BlockMeasurer = FakeMeasurer()): List<PageSlice> {
    val slices = ChapterPaginator(measurer).paginate(chapter, geometry)
    assertCovers(slices, chapter)
    assertPagesFit(slices, chapter, geometry, measurer)
    return slices
}
