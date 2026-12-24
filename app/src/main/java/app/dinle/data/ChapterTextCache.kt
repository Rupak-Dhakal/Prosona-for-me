package app.dinle.data

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.DramaMarkup
import app.dinle.core.format.BookFormat
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** v1.6: a PDF book's chapter text (PdfImporter.chapterText); kept as a function so this cache never sees PDFBox. */
typealias PdfChapterText = (BookId, File, Chapter, BookLanguage) -> ChapterText

/**
 * ChapterText is derived on demand, never persisted (PLAN §2.2). Three entries cover current ± 1 chapter,
 * which is what the reader (and later the playback prefetch) touches; a large chapter is a few MB of strings.
 * v1.6: the stored file's format picks the source, so the reader, playback, search and cast analysis (all of which
 * read through here) handle PDF books without knowing it.
 */
class ChapterTextCache(
    private val bookRepository: BookRepository,
    private val capacity: Int = 3,
    private val pdfText: PdfChapterText? = null,
) {
    private data class Key(val bookId: BookId, val chapterIndex: Int)

    private val lru = object : LinkedHashMap<Key, ChapterText>(capacity, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ChapterText>?): Boolean = size > capacity
    }

    suspend fun get(book: Book, chapterIndex: Int): ChapterText {
        val key = Key(book.id, chapterIndex)
        synchronized(lru) { lru[key] }?.let { return it }
        val text = load(book, chapterIndex)
        synchronized(lru) { lru[key] = text }
        return text
    }

    /**
     * v1.4 rc2 §13.4: the chapter, from the cache if it is there, else loaded like [get] but not cached. A whole-book
     * search reads every chapter once; going through [get] would push the chapters being read and listened to out of
     * this 3-entry LRU and make the reader and the playback prefetch parse them again. A hit does not count as a use
     * either: `lru[key]` would move the entry to the most-recent end (access order), so the lookup iterates instead,
     * which leaves the order alone.
     */
    suspend fun read(book: Book, chapterIndex: Int): ChapterText {
        val key = Key(book.id, chapterIndex)
        synchronized(lru) { lru.entries.firstOrNull { it.key == key }?.value }?.let { return it }
        return load(book, chapterIndex)
    }

    /** The chapter's play markup for the cast analysis (EPUB only), read from the file: nothing else needs it. */
    suspend fun dramaMarkup(book: Book, chapterIndex: Int): DramaMarkup? = withContext(Dispatchers.IO) {
        val file = File(bookRepository.filePath(book.id) ?: error("no file for book ${book.id.value}"))
        if (BookFormat.ofStoredFile(file) != BookFormat.EPUB) return@withContext null
        BookIndexer.dramaMarkup(file, book.chapters[chapterIndex], book.language)
    }

    private suspend fun load(book: Book, chapterIndex: Int): ChapterText = withContext(Dispatchers.IO) {
        val path = bookRepository.filePath(book.id) ?: error("no file for book ${book.id.value}")
        val file = File(path)
        val chapter = book.chapters[chapterIndex]
        when (BookFormat.ofStoredFile(file)) {
            BookFormat.PDF -> (pdfText ?: error("no PDF text source")).invoke(book.id, file, chapter, book.language)
            BookFormat.EPUB -> BookIndexer.chapterText(file, chapter, book.language)
        }
    }

    /** Segments depend on the language, so an override (or delete) drops the book's entries. */
    fun invalidate(bookId: BookId) {
        synchronized(lru) { lru.keys.removeAll { it.bookId == bookId } }
    }
}
