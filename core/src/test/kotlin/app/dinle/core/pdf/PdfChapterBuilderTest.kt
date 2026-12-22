package app.dinle.core.pdf

import app.dinle.core.cast.BookCastAnalyzer
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.search.BookTextSearcher
import app.dinle.core.search.SearchChapter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v1.6 spec §3.3. */
class PdfChapterBuilderTest {

    private fun body(page: Int): String =
        "This is page ${page + 1}. It carries a full sentence of body text, wide like a printed line.\n" +
            "\n" +
            "A second paragraph follows on page ${page + 1}, ending with a period as prose does."

    private fun document(
        pageCount: Int,
        outline: List<PdfOutlineEntry> = emptyList(),
        title: String? = "A Test Book",
        lang: String? = "en",
        text: (Int) -> String = ::body,
    ) = PdfDocumentInput(title, "Ada Writer", lang, (0 until pageCount).map { PdfPageText(it, text(it)) }, outline)

    @Test
    fun `without an outline pages are grouped in fixed 15-page chunks`() {
        val book = PdfChapterBuilder.build(document(40), fallbackTitle = null)
        assertEquals(listOf("Pages 1–15", "Pages 16–30", "Pages 31–40"), book.indexed.chapters.map { it.title })
        assertEquals(listOf(0 to 14, 15 to 29, 30 to 39), book.spans.map { it.firstPage to it.lastPage })
    }

    @Test
    fun `a one-page tail chunk is titled Page n, and Turkish books say Sayfa`() {
        assertEquals("Page 31", PdfChapterBuilder.chunkTitle(30, 30, BookLanguage.EN))
        val tr = PdfChapterBuilder.build(document(16, lang = "tr"), fallbackTitle = null)
        assertEquals(listOf("Sayfa 1–15", "Sayfa 16"), tr.indexed.chapters.map { it.title })
    }

    @Test
    fun `a valid outline gives one chapter per entry, with front matter before it`() {
        val outline = listOf(
            PdfOutlineEntry("Chapter One", 2, 0),
            PdfOutlineEntry("Chapter Two", 6, 0),
            PdfOutlineEntry("Chapter Three", 9, 0),
        )
        val book = PdfChapterBuilder.build(document(12, outline), fallbackTitle = null)
        assertEquals(listOf("Pages 1–2", "Chapter One", "Chapter Two", "Chapter Three"), book.indexed.chapters.map { it.title })
        assertEquals(listOf(0 to 1, 2 to 5, 6 to 8, 9 to 11), book.spans.map { it.firstPage to it.lastPage })
        assertEquals(listOf("pdf:pages=1-2", "pdf:pages=3-6", "pdf:pages=7-9", "pdf:pages=10-12"), book.indexed.chapters.map { it.href })
    }

    @Test
    fun `outline entries are sorted by page, deep and unresolvable ones dropped, the most specific kept per page`() {
        val outline = listOf(
            PdfOutlineEntry("Part One", 0, 0),
            PdfOutlineEntry("Chapter 1", 0, 1),
            PdfOutlineEntry("Section 1.1", 1, 2),
            PdfOutlineEntry("Broken link", -1, 0),
            PdfOutlineEntry("Beyond the end", 99, 0),
            PdfOutlineEntry("   ", 3, 0),
            PdfOutlineEntry("Chapter 2", 4, 1),
        )
        val spans = PdfChapterBuilder.outlineSpans(outline, pageCount = 8, language = BookLanguage.EN)!!
        assertEquals(listOf("Chapter 1" to (0 to 3), "Chapter 2" to (4 to 7)), spans.map { it.title to (it.firstPage to it.lastPage) })
    }

    @Test
    fun `an outline with fewer than two usable start pages falls back to chunks`() {
        assertNull(PdfChapterBuilder.outlineSpans(listOf(PdfOutlineEntry("Only", 0, 0)), 30, BookLanguage.EN))
        assertNull(PdfChapterBuilder.outlineSpans(listOf(PdfOutlineEntry("A", 0, 0), PdfOutlineEntry("B", 0, 0)), 30, BookLanguage.EN))
        val book = PdfChapterBuilder.build(document(20, listOf(PdfOutlineEntry("Only", 5, 0))), fallbackTitle = null)
        assertEquals(listOf("Pages 1–15", "Pages 16–20"), book.indexed.chapters.map { it.title })
    }

    @Test
    fun `an over-long outline chapter is split into 15-page parts`() {
        val outline = listOf(PdfOutlineEntry("Intro", 0, 0), PdfOutlineEntry("The Long Middle", 1, 0))
        val spans = PdfChapterBuilder.outlineSpans(outline, pageCount = 80, language = BookLanguage.EN)!!
        assertEquals("Intro", spans[0].title)
        assertEquals(listOf("The Long Middle", "The Long Middle (2)", "The Long Middle (3)"), spans.drop(1).take(3).map { it.title })
        assertEquals(1 to 15, spans[1].firstPage to spans[1].lastPage)
        assertEquals(79, spans.last().lastPage)
        assertTrue(spans.drop(1).all { it.lastPage - it.firstPage + 1 <= PdfChapterBuilder.PAGES_PER_CHUNK })
    }

    @Test
    fun `an outline chapter whose first paragraph is its title marks it as a heading`() {
        val outline = listOf(PdfOutlineEntry("The Beginning", 0, 0), PdfOutlineEntry("The End", 1, 0))
        val doc = document(2, outline) { p ->
            (if (p == 0) "The Beginning\n\n" else "THE END\n\n") + body(p)
        }
        val book = PdfChapterBuilder.build(doc, fallbackTitle = null)
        assertEquals(BlockKind.HEADING, book.blocks[0].first().kind)
        assertEquals(BlockKind.HEADING, book.blocks[1].first().kind)
        assertEquals(BlockKind.PARAGRAPH, book.blocks[0][1].kind)
    }

    @Test
    fun `chapters honour the book contract offsets`() {
        val book = PdfChapterBuilder.build(document(33), fallbackTitle = null)
        var start = 0
        book.indexed.chapters.forEachIndexed { i, chapter ->
            val text = book.chapterText(i, BookLanguage.EN)
            assertEquals(i, chapter.index)
            assertEquals(chapter.charCount, text.text.length)
            assertEquals(start, chapter.startCharInBook)
            assertTrue(text.segments.isNotEmpty())
            assertTrue(text.segments.all { it.end <= text.text.length && it.speakText.isNotBlank() })
            text.blocks.zipWithNext().forEach { (a, b) -> assertEquals(a.end + 1, b.start) }
            start += chapter.charCount
        }
    }

    @Test
    fun `the existing search and cast analysis run over PDF chapters`() {
        val doc = document(3) { p ->
            "“Where are you going?” asked Mary, looking at the old road beyond the gate of page $p.\n" +
                "“To the river,” said John, and he walked away without another word on page $p."
        }
        val book = PdfChapterBuilder.build(doc, fallbackTitle = null)
        val chapter = book.chapterText(0, BookLanguage.EN)
        val result = runBlocking {
            BookTextSearcher().search("river", 1) { SearchChapter(0, book.indexed.chapters[0].title, chapter.text) }
        }
        assertTrue(result.toString(), result.hits.isNotEmpty())
        val hit = result.hits.first()
        assertEquals("river", chapter.text.substring(hit.charOffset, hit.charOffset + hit.matchLength))
        val analyzer = BookCastAnalyzer(BookLanguage.EN)
        analyzer.add(chapter)
        val analysis = analyzer.finish()
        assertTrue(analysis.toString(), analysis.characters.isNotEmpty())
    }

    @Test
    fun `metadata comes from the document, else the file name`() {
        assertEquals("A Test Book", PdfChapterBuilder.build(document(1), "ignored.pdf").indexed.title)
        assertEquals("Ada Writer", PdfChapterBuilder.build(document(1), null).indexed.author)
        assertEquals("my great novel", PdfChapterBuilder.build(document(1, title = "Microsoft Word - draft3.docx"), "my_great_novel.PDF").indexed.title)
        assertEquals("PDF", PdfChapterBuilder.build(document(1, title = "  "), null).indexed.title)
        assertNull(PdfChapterBuilder.usableTitle("untitled"))
        assertNull(PdfChapterBuilder.usableTitle("report.pdf"))
    }

    @Test
    fun `language comes from Lang, else a Turkish guess, else unknown`() {
        assertEquals(BookLanguage.EN, PdfChapterBuilder.build(document(1, lang = "en-GB"), null).indexed.language)
        val turkish = document(1, lang = null) { "Işık sönünce çocuklar bahçedeki ağacın altında oturup uzun uzun konuştular. Şimdi gitmek istemiyorlardı." }
        assertEquals(BookLanguage.TR, PdfChapterBuilder.build(turkish, null).indexed.language)
        assertNull(PdfChapterBuilder.build(document(1, lang = null), null).indexed.language)
        assertEquals(BookLanguage.DE, PdfChapterBuilder.build(document(1, lang = "de"), null).indexed.language)
        assertEquals(BookLanguage.ES, PdfChapterBuilder.build(document(1, lang = "es-MX"), null).indexed.language)
        assertEquals(BookLanguage.FR, PdfChapterBuilder.build(document(1, lang = "fra"), null).indexed.language)
        assertEquals(BookLanguage.UK, PdfChapterBuilder.build(document(1, lang = "uk-UA"), null).indexed.language)
        assertEquals(BookLanguage.HI, PdfChapterBuilder.build(document(1, lang = "hi-IN"), null).indexed.language)
        assertEquals(BookLanguage.HI, PdfChapterBuilder.build(document(1, lang = "en"), null, BookLanguage.HI).indexed.language)
        assertNull(PdfChapterBuilder.build(document(1, lang = "ja"), null).indexed.language)
    }

    @Test
    fun `chunk titles follow the book language`() {
        assertEquals("Página 3", PdfChapterBuilder.chunkTitle(2, 2, BookLanguage.ES))
        assertEquals("Páginas 1–15", PdfChapterBuilder.chunkTitle(0, 14, BookLanguage.ES))
        assertEquals("Seite 3", PdfChapterBuilder.chunkTitle(2, 2, BookLanguage.DE))
        assertEquals("Seiten 1–15", PdfChapterBuilder.chunkTitle(0, 14, BookLanguage.DE))
        assertEquals("Pages 1–15", PdfChapterBuilder.chunkTitle(0, 14, null))
    }

    @Test
    fun `a scanned document is rejected as scanned or empty`() {
        try {
            PdfChapterBuilder.build(document(12) { "" }, null)
            fail("expected a rejection")
        } catch (e: PdfRejectedException) {
            assertEquals(PdfRejection.SCANNED_OR_EMPTY, e.reason)
        }
    }

    @Test
    fun `building is deterministic`() {
        val doc = document(31)
        assertEquals(PdfChapterBuilder.build(doc, null), PdfChapterBuilder.build(doc, null))
    }
}
