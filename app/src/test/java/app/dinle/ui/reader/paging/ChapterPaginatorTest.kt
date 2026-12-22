package app.dinle.ui.reader.paging

import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BlockKind.HEADING
import app.dinle.core.model.BlockKind.LIST_ITEM
import app.dinle.core.model.BlockKind.PARAGRAPH
import app.dinle.core.model.BlockKind.PREFORMATTED
import app.dinle.core.model.BlockKind.QUOTE
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** 10 chars per line (100 px at 10 px a char), 20 px lines, so a 200 px page holds 10 lines. */
class ChapterPaginatorTest {
    private val tenLines = PageGeometry(textColumnWidthPx = 100, pageHeightPx = 200f, blockGapPx = 10f)

    @Test fun aSingleShortBlockIsOnePage() {
        val chapter = chapterOf(PARAGRAPH to "Hello world.")
        assertEquals(listOf(PageSlice(0, 12)), paginateChecked(chapter, tenLines))
    }

    @Test fun blocksThatFillThePageExactlyStayOnOnePage() {
        // Five one-line blocks: 5 × 20 px + 4 gaps × 10 px = 140 px.
        val chapter = chapterOf(*Array(5) { PARAGRAPH to "Line $it." })
        val exact = tenLines.copy(pageHeightPx = 140f)
        assertEquals(listOf(PageSlice(0, chapter.text.length)), paginateChecked(chapter, exact))

        // One px less: the fifth block (and only it) moves on; the separator before it stays on page 1.
        val short = paginateChecked(chapter, exact.copy(pageHeightPx = 139f))
        assertEquals(listOf(PageSlice(0, chapter.blocks[4].start), PageSlice(chapter.blocks[4].start, chapter.text.length)), short)
    }

    @Test fun noGapAboveTheFirstBlockOfAPage() {
        // Page 2 holds blocks 2 and 3 in 20 + 10 + 20 = 50 px; a gap above block 2 would push block 3 out.
        val chapter = chapterOf(*Array(4) { PARAGRAPH to "Line $it." })
        val slices = paginateChecked(chapter, tenLines.copy(pageHeightPx = 50f))
        assertEquals(listOf(0, chapter.blocks[2].start), slices.map { it.startCharOffset })
    }

    @Test fun aPageNeverEndsInsideAHyphenatedWord() {
        // Like Hyphens.Auto, this measurer starts a line every 10 chars, even inside a word. "abc " repeats every 4
        // chars, so the 3-line cut at 30 falls inside a word ("ab|c"): the page ends at that word's start, 28.
        val hyphenating = object : BlockMeasurer {
            override fun measure(text: String, kind: BlockKind, maxWidthPx: Int): MeasuredText =
                FakeMeasured(IntArray((text.length + 9) / 10) { it * 10 }, 20f)
        }
        // "काम": the cut falls behind a vowel sign, which is no letter but still inside the word.
        for (word in listOf("abc", "काम")) {
            val chapter = chapterOf(PARAGRAPH to List(30) { word }.joinToString(" "))
            val slices = paginateChecked(chapter, tenLines.copy(pageHeightPx = 60f), hyphenating)
            assertEquals(word, 28, slices.first().endCharOffset)
            slices.drop(1).forEach { assertEquals("page starts at a word: $it", ' ', chapter.text[it.startCharOffset - 1]) }
        }
    }

    @Test fun aLongBlockIsSplitAtLineStarts() {
        val chapter = chapterOf(PARAGRAPH to words(50)) // 25 lines of 10 chars
        assertEquals(
            listOf(PageSlice(0, 100), PageSlice(100, 200), PageSlice(200, 249)),
            paginateChecked(chapter, tenLines),
        )
    }

    @Test fun aSplitFillsTheRoomLeftBelowEarlierBlocks() {
        // Heading (1 line) + gap 10 leaves 170 px: 8 lines of the paragraph, then the rest.
        val chapter = chapterOf(HEADING to "Title.", PARAGRAPH to words(50))
        val p = chapter.blocks[1].start
        val slices = paginateChecked(chapter, tenLines)
        assertEquals(listOf(0, p + 80, p + 180), slices.map { it.startCharOffset })
    }

    @Test fun aFragmentThatBreaksTallerAloneIsBackedOffOneLine() {
        // Measured alone, a fragment (not ending with the block's '.') is one line taller than inside its block.
        val measurer = object : FakeMeasurer() {
            override fun extraHeight(text: String): Float = if (text.endsWith(".")) 0f else 20f
        }
        val chapter = chapterOf(PARAGRAPH to words(50, last = "."))
        val slices = paginateChecked(chapter, tenLines, measurer)
        assertEquals(listOf(PageSlice(0, 90), PageSlice(90, 180), PageSlice(180, 250)), slices)
    }

    @Test fun aLineBrokenBlockSplitsWithNoBlankLineAtTheCut() {
        // v1.5.3 Dramatis Personæ: 25 names of 10 chars (a line each), one <br/> ('\n') apart, on 10-line pages.
        val names = List(25) { "PERSON%03d.".format(Locale.ROOT, it) }
        val chapter = chapterOf(HEADING to "Dramatis Personæ.", PARAGRAPH to names.joinToString("\n"))
        val block = chapter.blocks[1]
        val blockText = chapter.text.substring(block.start, block.end)
        val slices = paginateChecked(chapter, tenLines)

        // Heading (2 lines) + gap leave 7 name lines; then 10 a page: the '\n' at a cut costs no line on either side.
        assertEquals(listOf(0, block.start + 7 * 11, block.start + 17 * 11), slices.map { it.startCharOffset })
        val shown = slices.map { slice -> pageFragments(chapter, slice).last() }
        assertEquals(
            listOf(names.subList(0, 7), names.subList(7, 17), names.subList(17, 25)).map { it.joinToString("\n") },
            shown.map { chapter.text.substring(it.start, it.end) },
        )
        for (f in shown) {
            val drawn = chapter.text.substring(f.start, f.end)
            assertFalse("no blank top line: $f", drawn.startsWith("\n"))
            assertFalse("no blank bottom line: $f", drawn.endsWith("\n"))
            // Every drawn char maps back to itself through the block-local offset a tap uses.
            for (k in drawn.indices) assertEquals(drawn[k], blockText[blockLocalOffset(chapter, f, k)])
        }
    }

    @Test fun aLineStartOnTheBreakItselfNeverOpensAPage() {
        // A measurer that starts a line every 10 chars, so with 10-char lines and '\n' between them, every second
        // line start lands on a '\n'. One line a page: no page may open on the break.
        val blind = object : BlockMeasurer {
            override fun measure(text: String, kind: BlockKind, maxWidthPx: Int): MeasuredText =
                FakeMeasured(IntArray((text.length + 9) / 10) { it * 10 }, 20f)
        }
        val lines = List(6) { i -> ('A' + i).toString().repeat(10) }
        val chapter = chapterOf(PARAGRAPH to lines.joinToString("\n"))
        val slices = paginateChecked(chapter, tenLines.copy(pageHeightPx = 20f), blind)
        assertEquals(lines.indices.map { it * 11 }, slices.map { it.startCharOffset })
        assertEquals(lines, slices.map { s -> pageFragments(chapter, s).single().let { chapter.text.substring(it.start, it.end) } })
    }

    @Test fun aLineTallerThanThePageGetsAPageOfItsOwn() {
        val measurer = FakeMeasurer(lineHeightPx = 50f)
        val chapter = chapterOf(PARAGRAPH to words(6), PARAGRAPH to "End.")
        val slices = paginateChecked(chapter, tenLines.copy(pageHeightPx = 30f), measurer)
        // Three lines of the paragraph, then the short block: one line per page, none empty.
        assertEquals(listOf(0, 10, 20, chapter.blocks[1].start), slices.map { it.startCharOffset })
    }

    @Test fun aPageWithNoRoomAtAllStillAdvances() {
        val chapter = chapterOf(PARAGRAPH to words(10), QUOTE to words(4))
        val slices = paginateChecked(chapter, tenLines.copy(pageHeightPx = 0f, firstPageTopReservePx = 50f))
        assertEquals(7, slices.size) // 5 + 2 lines, one per page
    }

    @Test fun aMeasurerWithoutUsableLineStartsStillTerminates() {
        val degenerate = object : BlockMeasurer {
            override fun measure(text: String, kind: BlockKind, maxWidthPx: Int): MeasuredText =
                FakeMeasured(IntArray(3), lineHeight = 1_000f)
        }
        val chapter = chapterOf(PARAGRAPH to words(300), PARAGRAPH to words(3))
        val slices = ChapterPaginator(degenerate).paginate(chapter, tenLines)
        assertCovers(slices, chapter)
    }

    @Test fun aVeryLongParagraphPaginatesInLinearWork() {
        val chapter = chapterOf(PARAGRAPH to words(10_000)) // 49 999 chars, 5 000 lines
        val measurer = FakeMeasurer()
        val slices = paginateChecked(chapter, tenLines, measurer)
        assertEquals(500, slices.size)
        slices.dropLast(1).forEach { assertEquals(100, it.endCharOffset - it.startCharOffset) }
        // The check above re-measured every page once; the paginator's own share must stay a small multiple of n.
        val paginatorChars = measurer.measuredChars - chapter.text.length
        assertTrue("measured $paginatorChars chars", paginatorChars <= 12L * chapter.text.length)
    }

    @Test fun aHundredThousandCharChapterIsFast() {
        val blocks = List(400) { i ->
            when (i % 10) {
                0 -> HEADING to "Part $i."
                3 -> QUOTE to words(40)
                5 -> LIST_ITEM to words(12)
                7 -> PREFORMATTED to "code();"
                else -> PARAGRAPH to words(60 + (i * 37) % 120)
            }
        }
        val chapter = chapterOf(*blocks.toTypedArray(), PARAGRAPH to words(20_000))
        assertTrue(chapter.text.length > 100_000)
        val geometry = PageGeometry(400, 1_200f, 10f, quoteInsetPx = 20, listItemInsetPx = 20, headingExtraBottomPx = 6f)
        val measurer = FakeMeasurer()
        val t0 = System.nanoTime()
        val slices = ChapterPaginator(measurer).paginate(chapter, geometry)
        val millis = (System.nanoTime() - t0) / 1_000_000
        assertCovers(slices, chapter)
        assertTrue("measured ${measurer.measuredChars} chars", measurer.measuredChars <= 12L * chapter.text.length)
        assertTrue("took $millis ms", millis < 2_000)
        assertPagesFit(slices, chapter, geometry, FakeMeasurer())
    }

    @Test fun anEmptyChapterIsOneEmptyPage() {
        val empty = ChapterText(0, "", emptyList(), emptyList())
        assertEquals(listOf(PageSlice(0, 0)), paginateChecked(empty, tenLines))

        // Separators only, no blocks: still one page, covering the text.
        val blank = ChapterText(0, "\n \n", emptyList(), emptyList())
        assertEquals(listOf(PageSlice(0, 3)), paginateChecked(blank, tenLines))

        val onlyEmptyBlocks = ChapterText(0, "\n", listOf(Block(0, PARAGRAPH, 0, 0), Block(1, PARAGRAPH, 1, 1)), emptyList())
        assertEquals(listOf(PageSlice(0, 1)), paginateChecked(onlyEmptyBlocks, tenLines))
    }

    @Test fun textBetweenAndAroundBlocksIsAbsorbed() {
        val chapter = chapterOf(PARAGRAPH to "First block.", PARAGRAPH to "Second block.", prefix = "  ", separator = "\n\n", suffix = "\n ")
        val oneLinePages = PageGeometry(textColumnWidthPx = 200, pageHeightPx = 20f, blockGapPx = 10f)
        val slices = paginateChecked(chapter, oneLinePages)
        assertEquals(listOf(PageSlice(0, 16), PageSlice(16, chapter.text.length)), slices)
        assertEquals(0, slices.pageIndexFor(1))  // leading spaces
        assertEquals(0, slices.pageIndexFor(14)) // the "\n\n" between the blocks
        assertEquals(0, slices.pageIndexFor(15))
        assertEquals(1, slices.pageIndexFor(chapter.text.length - 1)) // trailing whitespace
    }

    @Test fun anEmptyBlockTakesNoSpaceAndBreaksNothing() {
        val text = "abcd abcd\n\nabcd abcd"
        val chapter = ChapterText(0, text, listOf(Block(0, PARAGRAPH, 0, 9), Block(1, PARAGRAPH, 10, 10), Block(2, PARAGRAPH, 11, 20)), emptyList())
        assertEquals(listOf(PageSlice(0, text.length)), paginateChecked(chapter, tenLines.copy(pageHeightPx = 50f)))
    }

    @Test fun theFirstPageReserveShrinksPageOne() {
        val chapter = chapterOf(PARAGRAPH to words(50))
        val slices = paginateChecked(chapter, tenLines.copy(firstPageTopReservePx = 60f))
        assertEquals(listOf(PageSlice(0, 70), PageSlice(70, 170), PageSlice(170, 249)), slices)
    }

    @Test fun theHeadingsExtraBottomTakesRoom() {
        val chapter = chapterOf(HEADING to "Title.", PARAGRAPH to words(20))
        val p = chapter.blocks[1].start
        val noExtra = tenLines.copy(pageHeightPx = 100f, blockGapPx = 0f)
        assertEquals(p + 40, paginateChecked(chapter, noExtra)[1].startCharOffset) // heading + 4 lines
        val extra = noExtra.copy(headingExtraBottomPx = 20f)
        assertEquals(p + 30, paginateChecked(chapter, extra)[1].startCharOffset) // heading + extra + 3 lines
    }

    @Test fun quoteAndListInsetsNarrowTheirText() {
        val threeLines = tenLines.copy(pageHeightPx = 60f)
        for (kind in listOf(QUOTE, LIST_ITEM)) {
            val chapter = chapterOf(kind to words(4)) // 19 chars: 2 lines at 10 a line, 4 lines at 5
            assertEquals(1, paginateChecked(chapter, threeLines).size)
            val inset = if (kind == QUOTE) threeLines.copy(quoteInsetPx = 50) else threeLines.copy(listItemInsetPx = 50)
            assertEquals(2, paginateChecked(chapter, inset).size)
            // The other kind's inset does not apply.
            val other = if (kind == QUOTE) threeLines.copy(listItemInsetPx = 50) else threeLines.copy(quoteInsetPx = 50)
            assertEquals(1, paginateChecked(chapter, other).size)
        }
    }

    @Test fun paginationIsDeterministic() {
        val chapter = mixedChapter()
        val a = ChapterPaginator(FakeMeasurer()).paginate(chapter, tenLines)
        val b = ChapterPaginator(FakeMeasurer()).paginate(chapter, tenLines)
        assertEquals(a, b)
    }

    @Test fun anAnchorStaysOnItsPageAcrossGeometries() {
        val chapter = mixedChapter()
        val geometries = listOf(
            tenLines,
            PageGeometry(60, 90f, 5f),
            PageGeometry(130, 333f, 7f, quoteInsetPx = 20, listItemInsetPx = 20, headingExtraBottomPx = 5f, firstPageTopReservePx = 80f),
            PageGeometry(250, 480f, 12f, quoteInsetPx = 30, listItemInsetPx = 10, headingExtraBottomPx = 8f, firstPageTopReservePx = 120f),
            PageGeometry(400, 1_000f, 10f, firstPageTopReservePx = 300f),
            PageGeometry(30, 25f, 10f),
        )
        val paginations = geometries.map { paginateChecked(chapter, it) }
        val len = chapter.text.length
        for (x in (0..len step 7) + len) {
            for (slices in paginations) {
                val page = slices.pageIndexFor(x)
                val s = slices[page]
                assertTrue("$x on $s", x in s.startCharOffset until s.endCharOffset || (x == len && page == slices.lastIndex))
            }
        }
        // Round trip: a page's start offset, re-paginated elsewhere and back, lands on the same page.
        val a = paginations[2]
        for (other in paginations) {
            for ((page, slice) in a.withIndex()) {
                val there = other.pageIndexFor(slice.startCharOffset)
                assertTrue(slice.startCharOffset in other[there].startCharOffset until other[there].endCharOffset)
                assertEquals(page, a.pageIndexFor(slice.startCharOffset))
            }
        }
    }

    private fun mixedChapter(): ChapterText = chapterOf(
        HEADING to "Chapter one.",
        PARAGRAPH to words(37),
        QUOTE to words(15),
        LIST_ITEM to words(3),
        LIST_ITEM to words(9),
        PREFORMATTED to "val x = 1",
        PARAGRAPH to "Short.",
        PARAGRAPH to words(120),
        HEADING to words(8),
        PARAGRAPH to "x".repeat(45), // one word longer than a line
        prefix = " ",
        suffix = "\n",
    )
}
