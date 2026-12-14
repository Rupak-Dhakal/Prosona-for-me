package app.dinle.core.backup

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class BackupOffsetTranslatorTest {
    private val sentences = listOf(
        "Alpha comes first in this little story.",
        "Beta is the second sentence right here.",
        "Gamma closes the whole chapter for good.",
    )

    /** The local book's text (the newer pipeline's). */
    private val fresh: ChapterText =
        BookIndexer.assemble(0, listOf(RawBlock(BlockKind.PARAGRAPH, sentences.joinToString(" "))), BookLanguage.EN)

    /** The backup's pipeline read the same chapter with a marker sentence in front. */
    private val oldText = "Old marker text that v1 kept in. " + sentences.joinToString(" ")

    private val h1 = Sha256.hex("book-1")
    private val h2 = Sha256.hex("book-2")

    private fun ChapterText.startOf(sentence: String): Pair<Int, Int> {
        val i = segments.indices.first { text.substring(segments[it].start, segments[it].end) == sentence }
        return i to segments[i].start
    }

    private fun book(hash: String = h1, textVersion: Int = 1, offset: Int? = oldText.indexOf(sentences[1]), lengths: Boolean = true) = BackupBook(
        contentHash = hash, title = "T", author = "A", language = "en", textVersion = textVersion, shelfStatus = "READING",
        finishedAtEpochMs = null, addedAtEpochMs = 10, estimatedChars = 1000, chapterIndex = offset?.let { 0 }, charOffset = offset,
        positionSource = offset?.let { "TTS" }, progressFraction = 0.4, updatedAtEpochMs = 500,
        chapters = if (lengths) listOf(BackupChapter(0, "c1.xhtml", "c1", oldText.length, 0)) else emptyList(),
    )

    private fun mark(hash: String? = h1, sentence: String = sentences[2], chapter: Int = 0, offset: Int = oldText.indexOf(sentence)) = BackupBookmark(
        bookContentHash = hash, bookTitleSnapshot = "T", chapterTitleSnapshot = "c1", chapterIndex = chapter, sentenceIndex = 3,
        charOffset = offset, quoteText = sentence, noteText = "  my words  ", isQuote = true, createdAtEpochMs = 50, updatedAtEpochMs = 70,
    )

    private fun data(books: List<BackupBook>, bookmarks: List<BackupBookmark>) = BackupData(books = books, bookmarks = bookmarks)

    private fun target(version: Int = 2, read: (Int) -> ChapterText? = { fresh }) = TranslationTarget(version, 1, read)

    @Test
    fun `an older backup's place and marks move onto the local text and nothing else changes`() {
        val other = book(hash = h2)
        val otherMark = mark(hash = h2)
        val input = data(listOf(book(), other), listOf(mark(chapter = 4), otherMark))

        val out = BackupOffsetTranslator.translate(input, mapOf(h1 to target()))

        val beta = fresh.startOf(sentences[1]).second
        assertEquals(book().copy(charOffset = beta, textVersion = 2), out.books[0])
        val gamma = fresh.startOf(sentences[2])
        // A chapter that is gone clamps into the book; quote, note, kind and timestamps stay the backup's.
        assertEquals(mark(chapter = 4).copy(chapterIndex = 0, sentenceIndex = gamma.first, charOffset = gamma.second), out.bookmarks[0])
        assertSame(other, out.books[1])
        assertSame(otherMark, out.bookmarks[1])
    }

    @Test
    fun `a backup of the same or a newer pipeline is left as it is`() {
        val input = data(listOf(book(textVersion = 2)), listOf(mark()))
        assertSame(input, BackupOffsetTranslator.translate(input, mapOf(h1 to target())))
        assertSame(input, BackupOffsetTranslator.translate(input, emptyMap()))
    }

    @Test
    fun `an unreadable chapter leaves the whole book untranslated`() {
        val input = data(listOf(book()), listOf(mark()))
        assertSame(input, BackupOffsetTranslator.translate(input, mapOf(h1 to target { null })))
    }

    @Test
    fun `without the backup's chapter lengths an offset stays where it is, snapped to its sentence`() {
        val inBeta = fresh.startOf(sentences[1]).second + 5
        val out = BackupOffsetTranslator.translate(data(listOf(book(offset = inBeta, lengths = false)), emptyList()), mapOf(h1 to target()))
        assertEquals(fresh.startOf(sentences[1]).second, out.books.single().charOffset)
    }

    @Test
    fun `a book without a saved place only takes the local version, and each chapter is assembled once`() {
        var reads = 0
        val input = data(listOf(book(offset = null)), listOf(mark(), mark(sentence = sentences[0]), mark(sentence = sentences[1])))

        val out = BackupOffsetTranslator.translate(input, mapOf(h1 to target { reads++; fresh }))

        assertEquals(book(offset = null).copy(textVersion = 2), out.books.single())
        assertEquals(sentences.map { fresh.startOf(it).second }.let { listOf(it[2], it[0], it[1]) }, out.bookmarks.map { it.charOffset })
        assertEquals(1, reads)
    }
}
