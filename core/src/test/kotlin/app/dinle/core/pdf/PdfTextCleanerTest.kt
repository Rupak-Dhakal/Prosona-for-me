package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6 spec §3.2. Page texts look like PDFTextStripper's: one visual line per '\n'. */
class PdfTextCleanerTest {

    private fun pages(vararg texts: String): List<PdfPageText> = texts.mapIndexed { i, t -> PdfPageText(i, t.trimIndent()) }

    private fun texts(blocks: List<RawBlock>): List<String> = blocks.map { it.text }

    @Test
    fun `soft wraps inside a paragraph become single spaces`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                """
                It was the best of times, it was the worst of times, it was
                the age of wisdom, it was the age of foolishness, it was the
                epoch of belief.
                """,
            ),
        )
        assertEquals(
            listOf("It was the best of times, it was the worst of times, it was the age of wisdom, it was the age of foolishness, it was the epoch of belief."),
            texts(blocks),
        )
    }

    /** v1.8.0: a danda ends a sentence, and with no capitals any letter may start the next paragraph. */
    @Test
    fun `a Hindi paragraph ends at a short line with a danda, in a Hindi book only`() {
        val page = pages(
            """
            तीन दिन से बारिश रुकी नहीं थी और नदी का पानी इतनी तेज़ी से
            बढ़ रहा था जितना किसी ने नहीं देखा था।
            उस रात कोई नहीं सोया। बूढ़ा मल्लाह लालटेन लिए किनारे पर चलता
            रहा जब तक आसमान धूसर न हो गया।
            """,
        )
        assertEquals(
            listOf(
                "तीन दिन से बारिश रुकी नहीं थी और नदी का पानी इतनी तेज़ी से बढ़ रहा था जितना किसी ने नहीं देखा था।",
                "उस रात कोई नहीं सोया। बूढ़ा मल्लाह लालटेन लिए किनारे पर चलता रहा जब तक आसमान धूसर न हो गया।",
            ),
            texts(PdfTextCleaner.clean(page, BookLanguage.HI)),
        )
        assertEquals(1, PdfTextCleaner.clean(page).size)
    }

    @Test
    fun `a short sentence-ending line followed by a capital starts a new paragraph`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                """
                The rain had not stopped for three days and the river was rising
                faster than anyone had seen.
                Nobody slept that night. The old ferryman walked the bank with a
                lantern until the sky turned grey.
                """,
            ),
        )
        assertEquals(
            listOf(
                "The rain had not stopped for three days and the river was rising faster than anyone had seen.",
                "Nobody slept that night. The old ferryman walked the bank with a lantern until the sky turned grey.",
            ),
            texts(blocks),
        )
    }

    @Test
    fun `an empty line from the extractor is a paragraph break`() {
        val blocks = PdfTextCleaner.clean(pages("First paragraph ends here.\n\nSecond paragraph starts here."))
        assertEquals(listOf("First paragraph ends here.", "Second paragraph starts here."), texts(blocks))
    }

    @Test
    fun `English hyphenation across a line break is removed before a lowercase letter`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                """
                The committee published an extraordinarily long and compli-
                cated report about the infra-
                structure of the northern provinces.
                """,
            ),
        )
        assertEquals(
            listOf("The committee published an extraordinarily long and complicated report about the infrastructure of the northern provinces."),
            texts(blocks),
        )
    }

    @Test
    fun `Turkish hyphenation joins words with dotless i and cedilla letters`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                """
                Akşam olunca kasabanın bütün çocukları meydandaki eski kitap-
                lığın önünde toplanır, ihtiyar kütüphaneciyi beklerlerdi. Ka-
                şıkçı Mehmet'in dükkânı da hemen yanı başındaydı ve
                ışıkları gece yarısına kadar sönmezdi.
                """,
            ),
        )
        assertEquals(
            listOf(
                "Akşam olunca kasabanın bütün çocukları meydandaki eski kitaplığın önünde toplanır, ihtiyar " +
                    "kütüphaneciyi beklerlerdi. Kaşıkçı Mehmet'in dükkânı da hemen yanı başındaydı ve ışıkları gece yarısına kadar sönmezdi.",
            ),
            texts(blocks),
        )
    }

    @Test
    fun `a hyphen before a capital stays and joins without a space`() {
        assertEquals("Türk-Yunan", PdfTextCleaner.joinText("Türk-", "Yunan"))
        assertEquals("Anglo-Saxon", PdfTextCleaner.joinText("Anglo-", "Saxon"))
    }

    @Test
    fun `a soft hyphen and an em dash at a line end join without a space`() {
        assertEquals("together", PdfTextCleaner.joinText("toge\u00AD", "ther"))
        assertEquals("İstanbul", PdfTextCleaner.joinText("İstan\u00AD", "bul"))
        assertEquals("waited—and", PdfTextCleaner.joinText("waited—", "and"))
        assertEquals("one - two", PdfTextCleaner.joinText("one -", "two"))
    }

    @Test
    fun `ligatures are expanded and odd spaces collapse`() {
        assertEquals("first official flow", PdfTextCleaner.normalizeLine("  ﬁrst  oﬃcial\u00A0\tﬂow "))
    }

    @Test
    fun `standalone page numbers at the page edge are removed`() {
        val body = "This line is long enough to be ordinary body text on the page."
        val blocks = PdfTextCleaner.clean(
            pages(
                "$body\n1",
                "$body\n- 2 -",
                "Page 3\n$body",
                "$body\n4 / 4",
            ),
        )
        assertTrue(texts(blocks).toString(), texts(blocks).none { it.any(Char::isDigit) })
    }

    @Test
    fun `printed page numbers offset by the front matter are recognised`() {
        // The printed numbering starts at 1 on the fourth PDF page.
        val body = "A sentence that fills most of the printed line in this book."
        val blocks = PdfTextCleaner.clean(pages("Title page.", "$body\nix", "$body", "$body\n1", "$body\n2", "$body\n3"))
        assertTrue(texts(blocks).toString(), texts(blocks).none { it.endsWith(" 1") || it.endsWith(" 2") || it.endsWith(" 3") })
    }

    @Test
    fun `running headers and footers repeated on most pages are removed`() {
        val pages = (0 until 6).map { i ->
            PdfPageText(
                i,
                "THE SILENT RIVER\nThe water was cold and still on morning number $i of the long winter.\n© 2026 Example Press · ${i + 1}",
            )
        }
        val text = texts(PdfTextCleaner.clean(pages)).joinToString(" ")
        assertFalse(text, text.contains("SILENT RIVER"))
        assertFalse(text, text.contains("Example Press"))
        assertTrue(text, text.contains("morning number 5"))
    }

    @Test
    fun `alternating chapter-title headers on every other page are removed`() {
        // Book title on even pages, chapter title on odd pages: each occurs on half the pages at most.
        val pages = (0 until 40).map { i ->
            val header = when {
                i % 2 == 0 -> "${i + 1} A Long Book"
                i < 20 -> "The First Chapter ${i + 1}"
                else -> "The Second Chapter ${i + 1}"
            }
            PdfPageText(i, "$header\nBody sentence number $i continues the long story of the long book here.")
        }
        val text = texts(PdfTextCleaner.clean(pages)).joinToString(" ")
        assertFalse(text, text.contains("A Long Book"))
        assertFalse(text, text.contains("The First Chapter"))
        assertFalse(text, text.contains("The Second Chapter"))
        assertTrue(text, text.contains("Body sentence number 39"))
    }

    @Test
    fun `numbered chapter headings at page tops are not mistaken for running headers`() {
        val pages = (0 until 30).map { i ->
            val top = if (i % 10 == 0) "Chapter ${i / 10 + 1}\n" else ""
            PdfPageText(i, "${top}This page holds an ordinary sentence of the story, number $i.")
        }
        val blocks = PdfTextCleaner.clean(pages)
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3"), blocks.filter { it.kind == BlockKind.HEADING }.map { it.text })
    }

    @Test
    fun `a heading cue on a short standalone line becomes a heading in English and Turkish`() {
        assertTrue(PdfTextCleaner.isHeadingCue("CHAPTER ONE"))
        assertTrue(PdfTextCleaner.isHeadingCue("BİRİNCİ BÖLÜM"))
        assertTrue(PdfTextCleaner.isHeadingCue("GİRİŞ"))
        assertTrue(PdfTextCleaner.isHeadingCue("3. Bölüm"))
        assertTrue(PdfTextCleaner.isHeadingCue("IV. Part"))
        assertFalse(PdfTextCleaner.isHeadingCue("The book of the dead was on the table."))
        val blocks = PdfTextCleaner.clean(pages("Chapter 7\nThe morning came grey and cold over the hills behind the town."))
        assertEquals(BlockKind.HEADING, blocks.first().kind)
        assertEquals("Chapter 7", blocks.first().text)
    }

    @Test
    fun `short standalone lines such as verse stay separate paragraphs`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                """
                This introduction is an ordinary paragraph of prose, wide as a page line.
                The rose is red
                The sky is wide
                Then prose resumes again with a long and ordinary sentence here.
                """,
            ),
        )
        assertEquals(
            listOf(
                "This introduction is an ordinary paragraph of prose, wide as a page line.",
                "The rose is red",
                "The sky is wide",
                "Then prose resumes again with a long and ordinary sentence here.",
            ),
            texts(blocks),
        )
    }

    @Test
    fun `an unfinished paragraph continues on the next page, hyphen included`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                "He opened the door slowly and looked into the dark room, where the old exam-",
                "ple of the family portrait still hung above the fireplace.",
            ),
        )
        assertEquals(
            listOf("He opened the door slowly and looked into the dark room, where the old example of the family portrait still hung above the fireplace."),
            texts(blocks),
        )
    }

    @Test
    fun `a finished paragraph does not swallow the next page's first paragraph`() {
        val blocks = PdfTextCleaner.clean(
            pages(
                "The first page ends with a complete sentence that closes the paragraph.",
                "The second page starts a brand new paragraph with a capital letter.",
            ),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `a false paragraph break from the extractor before a lowercase word is undone`() {
        val blocks = PdfTextCleaner.clean(pages("She walked down to the harbour where the\n\nboats were waiting for the tide."))
        assertEquals(listOf("She walked down to the harbour where the boats were waiting for the tide."), texts(blocks))
    }

    @Test
    fun `a title page line is not glued to the next page's text`() {
        val blocks = PdfTextCleaner.clean(pages("Moby Dick", "Call me Ishmael. Some years ago, never mind how long precisely, I went to sea."))
        assertEquals(listOf("Moby Dick", "Call me Ishmael. Some years ago, never mind how long precisely, I went to sea."), texts(blocks))
    }

    @Test
    fun `blocks never contain line breaks and are text-cleaned`() {
        val blocks = PdfTextCleaner.clean(pages("Zero\u200Bwidth   and  e\u0301 composed text, written plainly on one line of the page."))
        assertTrue(blocks.all { '\n' !in it.text })
        assertEquals("Zerowidth and é composed text, written plainly on one line of the page.", blocks.single().text)
    }

    @Test
    fun `an image-only document is scanned or empty`() {
        val scanned = PdfTextCleaner.cleanPages((0 until 20).map { PdfPageText(it, "") })
        assertTrue(PdfTextCleaner.isScannedOrEmpty(scanned))
        assertTrue(PdfTextCleaner.isScannedOrEmpty(emptyList()))
    }

    @Test
    fun `a scan with a text stamp on every page is still scanned`() {
        val stamped = PdfTextCleaner.cleanPages((0 until 30).map { PdfPageText(it, "Scanned by PhoneScan") })
        assertTrue(PdfTextCleaner.isScannedOrEmpty(stamped))
    }

    @Test
    fun `a scan whose only text is a short title page is scanned`() {
        val pages = listOf(PdfPageText(0, "A Book Title By Someone Long Enough To Count As Text")) +
            (1 until 40).map { PdfPageText(it, "") }
        assertTrue(PdfTextCleaner.isScannedOrEmpty(PdfTextCleaner.cleanPages(pages)))
    }

    @Test
    fun `a text document with some picture pages is not scanned`() {
        val pages = (0 until 10).map { i -> PdfPageText(i, if (i % 3 == 0) "" else "Readable text sits on this page of the document, number $i.") }
        assertFalse(PdfTextCleaner.isScannedOrEmpty(PdfTextCleaner.cleanPages(pages)))
    }
}
