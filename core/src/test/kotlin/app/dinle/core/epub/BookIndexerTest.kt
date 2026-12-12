package app.dinle.core.epub

import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.MAX_SEGMENT_CHARS
import app.dinle.core.model.MIN_SEGMENT_CHARS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookIndexerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun chapterTexts(file: File): List<ChapterText> {
        val book = BookIndexer.index(file)
        return book.chapters.map { BookIndexer.chapterText(file, it, book.language ?: BookLanguage.EN) }
    }

    @Test
    fun epub2WithNcx() {
        val file = EpubFixtures.epub2(tmp.root)
        val book = BookIndexer.index(file)
        assertEquals("İki Şehrin Hikâyesi", book.title)
        assertEquals("Ayşe Yılmaz", book.author)
        assertEquals(BookLanguage.TR, book.language)
        assertEquals("OEBPS/Images/cover.jpg", book.coverHref)
        // Non-linear notes.xhtml is excluded; NCX child with a #fragment doesn't override its parent's title.
        assertEquals(listOf("Birinci Bölüm", "İkinci Bölüm", "Üçüncü Kısım", "Chapter 4"), book.chapters.map { it.title })
        assertEquals(
            listOf("OEBPS/Text/Bölüm 1.xhtml", "OEBPS/Text/c2.xhtml", "OEBPS/Text/c3.xhtml", "OEBPS/Text/c4.xhtml"),
            book.chapters.map { it.href },
        )
        assertEquals(listOf(0, 1, 2, 3), book.chapters.map { it.index })
        assertCountsAndPrefixSums(file)
    }

    @Test
    fun epub3WithNav() {
        val file = EpubFixtures.epub3(tmp.root)
        val book = BookIndexer.index(file)
        assertEquals("A Tale of Two Tests", book.title)
        assertEquals("Jane Doe", book.author)
        assertEquals(BookLanguage.EN, book.language)
        assertEquals("EPUB/images/cover.png", book.coverHref)
        assertEquals(listOf("Chapter One", "Chapter Two"), book.chapters.map { it.title })
        assertEquals(listOf("EPUB/text/ch1.xhtml", "EPUB/text/ch2.xhtml"), book.chapters.map { it.href })
        assertCountsAndPrefixSums(file)
    }

    private fun assertCountsAndPrefixSums(file: File) {
        val book = BookIndexer.index(file)
        val texts = chapterTexts(file)
        var sum = 0
        book.chapters.zip(texts).forEach { (chapter, text) ->
            assertEquals("charCount of ${chapter.href}", text.text.length, chapter.charCount)
            assertEquals(sum, chapter.startCharInBook)
            sum += chapter.charCount
        }
    }

    @Test
    fun blockExtractionRules() {
        val file = EpubFixtures.epub2(tmp.root)
        val first = chapterTexts(file)[0]
        val blocks = first.blocks.map { first.text.substring(it.start, it.end) }
        assertEquals(
            listOf(
                "Birinci Bölüm",
                "Dr. Ayşe geldi. Prof. Dr. Kaya ise gelmedi.",
                "1. Dünya Savaşı 1914'te başladı. İstanbul'a gittik... Orada kaldık.",
                "Satır bir\nsatır iki.", // v1.5.3: the <br/> is a line break, in the place of its old space
                "«Neden?» diye sordu.",
                "Elma",
                "Armut ve kiraz aldık.",
                "Doğrudan div metni burada duruyor.",
            ),
            blocks,
        )
        assertEquals(
            listOf(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.PARAGRAPH, BlockKind.PARAGRAPH,
                BlockKind.QUOTE, BlockKind.LIST_ITEM, BlockKind.LIST_ITEM, BlockKind.PARAGRAPH),
            first.blocks.map { it.kind },
        )
        assertFalse(first.text.contains("gizli"))
        assertFalse(first.text.contains("Dipnot"))
        assertEquals(blocks.joinToString("\n"), first.text)
    }

    @Test
    fun segmentsAndSpeakText() {
        val file = EpubFixtures.epub2(tmp.root)
        val first = chapterTexts(file)[0]
        val segs = first.segments.map { first.text.substring(it.start, it.end) }
        assertTrue(segs.contains("Dr. Ayşe geldi."))
        assertTrue(segs.contains("Orada kaldık."))
        val ww1 = first.segments.first { first.text.substring(it.start, it.end).startsWith("1. Dünya") }
        assertEquals("birinci Dünya Savaşı bin dokuz yüz on dörtte başladı.", ww1.speakText)
        assertEquals(first.segments.indices.toList(), first.segments.map { it.index })
    }

    @Test
    fun preformattedBlockKind() {
        val ch2 = chapterTexts(EpubFixtures.epub3(tmp.root))[1]
        assertEquals(BlockKind.PREFORMATTED, ch2.blocks.last().kind)
        assertEquals("code block here", ch2.text.substring(ch2.blocks.last().start, ch2.blocks.last().end))
    }

    /** §Phase 2 verification: invariants over every fixture chapter. */
    @Test
    fun chapterTextInvariants() {
        val all = chapterTexts(EpubFixtures.epub2(tmp.root)) + chapterTexts(EpubFixtures.epub3(tmp.root))
        for (ct in all) {
            ct.blocks.zipWithNext().forEach { (a, b) -> assertEquals("one \\n between blocks", a.end + 1, b.start) }
            ct.blocks.forEachIndexed { i, b -> assertEquals(i, b.index); assertTrue(b.end > b.start) }
            ct.segments.zipWithNext().forEach { (a, b) -> assertTrue("sorted, no overlap", a.end <= b.start) }
            for (seg in ct.segments) {
                val block = ct.blocks[seg.blockIndex]
                assertTrue("inside block", seg.start >= block.start && seg.end <= block.end)
                val len = seg.end - seg.start
                assertTrue("len ≤ MAX: $len", len <= MAX_SEGMENT_CHARS)
                val inBlock = ct.segments.filter { it.blockIndex == seg.blockIndex }
                // §3.2 merges a short piece only into the *next* one, so a block's last segment may stay short
                // (golden: "… on Friday." · "He left."). Everything else must reach MIN.
                if (inBlock.size > 1 && seg != inBlock.last()) assertTrue("len ≥ MIN: $len", len >= MIN_SEGMENT_CHARS)
                assertFalse(ct.text.substring(seg.start, seg.end).let { it.isBlank() || it != it.trim() })
            }
            // Every non-blank char of every block is covered by exactly one segment.
            for (block in ct.blocks) {
                val covered = ct.segments.filter { it.blockIndex == block.index }.sumOf { it.end - it.start }
                val text = ct.text.substring(block.start, block.end)
                val gaps = text.length - covered
                assertTrue("gaps are whitespace only", gaps >= 0 && gaps <= text.count { it == ' ' })
            }
        }
    }

    @Test
    fun hrefResolution() {
        assertEquals("OEBPS/Text/Bölüm 1.xhtml", EpubArchive.resolve("OEBPS/content.opf", "Text/B%C3%B6l%C3%BCm%201.xhtml#x"))
        assertEquals("EPUB/text/ch1.xhtml", EpubArchive.resolve("EPUB/nav/nav.xhtml", "../text/ch1.xhtml#p1"))
        assertEquals("a.xhtml", EpubArchive.resolve("content.opf", "./a.xhtml"))
        assertEquals("x/a.xhtml", EpubArchive.resolve("x/content.opf", "/x/a.xhtml"))
    }
}
