package app.dinle.importer

import android.content.ContentResolver
import app.dinle.core.backup.BackupFormat
import app.dinle.core.backup.Sha256
import app.dinle.core.epub.BookIndexer
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.PositionRepository
import app.dinle.data.db.BookEntity
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.db.BookmarkKind
import app.dinle.data.db.ChapterEntity
import app.dinle.data.db.PositionDao
import app.dinle.data.db.PositionEntity
import app.dinle.data.repository.BookmarkRepository
import app.dinle.data.repository.FakeBookmarkDao
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v1.6.2: a book indexed by pipeline 1 is re-indexed (on open, or when a backup's file arrives) and everything the user
 * saved against the old text moves onto the new one: the reading position and every bookmark and quote. Only locations
 * change; the user's notes, sentence texts, kinds and timestamps stay exactly as they were.
 *
 * The moved position is on disk when the call returns (no caller-side flush), and the row states the new pipeline only
 * after the offsets moved: a remap cut short never leaves old offsets under a new version.
 */
class EpubImporterRemapTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** What pipeline 2 extracts from the fixture EPUB: one paragraph of three sentences. */
    private val sentences = listOf(
        "Alpha comes first in this little story.",
        "Beta is the second sentence right here.",
        "Gamma closes the whole chapter for good.",
    )
    private val epub = PdfImportFixtures.epubBytes(sentences.joinToString(" "))
    private val hash = Sha256.hex(epub)
    private val id = BookId(BackupFormat.bookIdFor(hash))

    /** The same chapter as pipeline 1 is pretended to have read it: an extra marker sentence in front. */
    private val oldText = "Old marker text that v1 kept in. " + sentences.joinToString(" ")
    private val oldLen = oldText.length

    private val dao = InMemoryBookDao()
    private val books = BookRepository(dao)
    private val savedPositions = NoPositionsDao()

    /** The book row's textVersion at each position write. */
    private val versionAtPositionWrite = ArrayList<Int?>()
    private val positionDao: PositionDao = object : PositionDao by savedPositions {
        override suspend fun upsert(position: PositionEntity) {
            versionAtPositionWrite += dao.books[position.bookId]?.textVersion
            savedPositions.upsert(position)
        }
    }
    private val bookmarkDao = FakeBookmarkDao()
    private lateinit var importer: EpubImporter
    private lateinit var positions: PositionRepository

    private fun TestScope.setUp() {
        positions = PositionRepository(positionDao, backgroundScope)
        importer = EpubImporter(
            contentResolver = object : ContentResolver(null) {},
            booksDir = tmp.newFolder("books"),
            coversDir = tmp.newFolder("covers"),
            books = books,
            positions = positions,
            cache = ChapterTextCache(books),
            bookmarks = BookmarkRepository(bookmarkDao),
        )
    }

    private fun mark(kind: String, chapterIndex: Int, sentenceIndex: Int, sentence: String, note: String?) = BookmarkEntity(
        bookId = id.value,
        bookTitleSnapshot = "Epub Book",
        chapterIndex = chapterIndex,
        sentenceIndex = sentenceIndex,
        charOffset = oldText.indexOf(sentence),
        chapterTitleSnapshot = "c1",
        sentenceText = sentence,
        kind = kind,
        note = note,
        createdAtEpochMs = 555L,
        updatedAtEpochMs = 777L,
    )

    /** Pipeline 1's saved state: the place on "Gamma", a bookmark on "Beta" and a noted quote on "Gamma". */
    private suspend fun saveOldMarks() {
        positionDao.upsert(PositionEntity(id.value, 0, oldText.indexOf(sentences[2]), "TTS", 123L))
        bookmarkDao.insert(mark(BookmarkKind.BOOKMARK, 0, 2, sentences[1], note = null))
        // A row whose chapter no longer exists (chapter count changed): it clamps into the book.
        bookmarkDao.insert(mark(BookmarkKind.QUOTE, 4, 3, sentences[2], note = "  my own words  "))
    }

    private fun ChapterText.startOf(sentence: String): Pair<Int, Int> {
        val i = segments.indices.first { text.substring(segments[it].start, segments[it].end) == sentence }
        return i to segments[i].start
    }

    private suspend fun assertRemapped(file: File) {
        val book = books.book(id)!!
        assertEquals(TEXT_PIPELINE_VERSION, book.textVersion)
        val fresh = BookIndexer.chapterText(file, book.chapters[0], BookLanguage.EN)
        assertEquals(sentences, fresh.segments.map { fresh.text.substring(it.start, it.end) })

        // The place maps proportionally and snaps to the start of the sentence it lands in. It is already on disk, and
        // it was written while the row still stated pipeline 1.
        val mapped = (oldText.indexOf(sentences[2]).toLong() * fresh.text.length / oldLen).toInt()
        assertEquals(2, savedPositions.saved.size)
        assertEquals(1, versionAtPositionWrite.last())
        val place = savedPositions.saved.last()
        assertEquals(0, place.chapterIndex)
        assertEquals(fresh.segments[fresh.segmentIndexAt(mapped)].start, place.charOffset)
        assertEquals("TTS", place.source)
        assertEquals(123L, place.updatedAtMillis)

        val (beta, gamma) = bookmarkDao.rows.value
        assertEquals(fresh.startOf(sentences[1]), beta.sentenceIndex to beta.charOffset)
        assertEquals(0, gamma.chapterIndex)
        assertEquals(fresh.startOf(sentences[2]), gamma.sentenceIndex to gamma.charOffset)
        // Nothing but the location moved.
        assertEquals(mark(BookmarkKind.BOOKMARK, 0, 2, sentences[1], null).copy(id = beta.id, sentenceIndex = beta.sentenceIndex, charOffset = beta.charOffset), beta)
        assertEquals("  my own words  ", gamma.note)
        assertEquals(777L, gamma.updatedAtEpochMs)
        assertEquals(555L, gamma.createdAtEpochMs)
        assertEquals(sentences[2], gamma.sentenceText)
        assertEquals(BookmarkKind.QUOTE, gamma.kind)
        assertEquals(listOf("updateLocation", "updateLocation"), bookmarkDao.writes.filter { it != "insert" })
    }

    @Test
    fun `reindexIfStale moves the position and every bookmark of a pipeline 1 book`() = runTest {
        setUp()
        assertEquals(ImportResult.Imported(id), importer.importFrom { epub.inputStream() })
        // Make the stored row what pipeline 1 left behind: version 1 and the old chapter length.
        dao.books[id.value] = dao.books.getValue(id.value).copy(textVersion = 1)
        dao.chapters[id.value] = dao.chapters.getValue(id.value).map { it.copy(charCount = oldLen) }
        saveOldMarks()

        val fresh = importer.reindexIfStale(books.book(id)!!)

        assertEquals(TEXT_PIPELINE_VERSION, fresh.textVersion)
        assertRemapped(File(dao.books.getValue(id.value).filePath))
    }

    @Test
    fun `a current book is not re-indexed and its marks are left alone`() = runTest {
        setUp()
        importer.importFrom { epub.inputStream() }
        saveOldMarks()
        val before = bookmarkDao.rows.value
        val book = books.book(id)!!
        assertEquals(book, importer.reindexIfStale(book))
        assertEquals(before, bookmarkDao.rows.value)
        assertEquals(1, savedPositions.saved.size)
    }

    @Test
    fun `rehydrating a pipeline 1 backup remaps the restored position and bookmarks`() = runTest {
        setUp()
        // What PlanApplier inserts for a restored book: the user's row, its chapter skeleton, no file yet.
        dao.upsertBook(
            BookEntity(
                id = id.value, title = "Restored", author = null, languageTag = "en", coverPath = null,
                textVersion = 1, filePath = "", addedAtMillis = 1L, contentHash = hash, epubMissing = true,
            ),
        )
        dao.upsertChapters(listOf(ChapterEntity(id.value, 0, "c1.xhtml", "c1", oldLen, 0)))
        saveOldMarks()

        val staged = tmp.newFile("staged.epub").apply { writeBytes(epub) }
        assertTrue(importer.rehydrateFromFile(staged, hash))

        assertEquals("Restored", dao.books.getValue(id.value).title)
        assertRemapped(File(dao.books.getValue(id.value).filePath))
    }

    @Test
    fun `rehydrating a backup of the current pipeline keeps its offsets`() = runTest {
        setUp()
        dao.upsertBook(
            BookEntity(
                id = id.value, title = "Restored", author = null, languageTag = "en", coverPath = null,
                textVersion = TEXT_PIPELINE_VERSION, filePath = "", addedAtMillis = 1L, contentHash = hash, epubMissing = true,
            ),
        )
        dao.upsertChapters(listOf(ChapterEntity(id.value, 0, "c1.xhtml", "c1", oldLen, 0)))
        saveOldMarks()
        val before = bookmarkDao.rows.value

        assertTrue(importer.rehydrateFromFile(tmp.newFile("staged.epub").apply { writeBytes(epub) }, hash))

        assertEquals(before, bookmarkDao.rows.value)
        assertEquals(oldText.indexOf(sentences[2]), savedPositions.saved.last().charOffset)
    }

    /** v1.8.0: a Hindi EPUB without a language comes in as English, and is put right from its sheet. */
    @Test
    fun `a book corrected to Hindi gets its joiners back and its marks move with the text`() = runTest {
        setUp()
        val first = "प्रत्येक क्\u200Dया और रक्\u200Cषा यहाँ है।"
        val last = "दूसरा वाक्य यहाँ समाप्त होता है।"
        val bytes = PdfImportFixtures.epubBytes("$first $last")
        val book = BookId(BackupFormat.bookIdFor(Sha256.hex(bytes)))
        importer.importFrom { bytes.inputStream() }
        val file = File(dao.books.getValue(book.value).filePath)
        suspend fun text() = books.book(book)!!.let { BookIndexer.chapterText(file, it.chapters[0], it.language) }
        val asEnglish = text().text
        assertEquals("$first $last".replace(Regex("[\u200C\u200D]"), ""), asEnglish)
        bookmarkDao.insert(
            mark(BookmarkKind.QUOTE, 0, 0, last, note = null).copy(bookId = book.value, charOffset = asEnglish.indexOf(last)),
        )

        importer.setLanguage(book, BookLanguage.HI)

        assertEquals(BookLanguage.HI, books.book(book)!!.language)
        val hindi = text()
        assertEquals("$first $last", hindi.text)
        assertEquals(hindi.text.length, books.book(book)!!.chapters[0].charCount)
        val quote = bookmarkDao.rows.value.single()
        assertEquals(hindi.startOf(last), quote.sentenceIndex to quote.charOffset)
        assertEquals(asEnglish.indexOf(last) + 2, quote.charOffset)

        // Between two other languages the text stays, and so do the row and the marks.
        importer.setLanguage(book, BookLanguage.EN)
        val row = dao.books.getValue(book.value)
        val marks = bookmarkDao.rows.value
        importer.setLanguage(book, BookLanguage.RU)
        assertEquals(row.copy(languageTag = "ru"), dao.books.getValue(book.value))
        assertEquals(marks, bookmarkDao.rows.value)
        assertEquals(asEnglish, text().text)
    }

    /** v1.8.0: an Arabic book keeps its joiners (as in the Hijri year's "ه") too, and gives them up again. */
    @Test
    fun `a book corrected to Arabic and back moves its marks both ways`() = runTest {
        setUp()
        val first = "وقع ذلك سنة 1445 ه\u200D في أول الصيف."
        val last = "وهذه جملة أخيرة في الصفحة؟"
        val bytes = PdfImportFixtures.epubBytes("$first $last")
        val book = BookId(BackupFormat.bookIdFor(Sha256.hex(bytes)))
        importer.importFrom { bytes.inputStream() }
        val file = File(dao.books.getValue(book.value).filePath)
        suspend fun text() = books.book(book)!!.let { BookIndexer.chapterText(file, it.chapters[0], it.language) }
        val asEnglish = text().text
        bookmarkDao.insert(
            mark(BookmarkKind.QUOTE, 0, 0, last, note = null).copy(bookId = book.value, charOffset = asEnglish.indexOf(last)),
        )

        importer.setLanguage(book, BookLanguage.AR)
        val arabic = text()
        assertEquals("$first $last", arabic.text)
        val quote = bookmarkDao.rows.value.single()
        assertEquals(arabic.startOf(last), quote.sentenceIndex to quote.charOffset)
        assertEquals(asEnglish.indexOf(last) + 1, quote.charOffset)

        importer.setLanguage(book, BookLanguage.TR)
        // Without capitals Turkish reads both as one sentence, and a mark sits on a sentence's start. Its text is kept, though.
        assertEquals(asEnglish, text().text)
        assertEquals(0, bookmarkDao.rows.value.single().charOffset)
        importer.setLanguage(book, BookLanguage.AR)
        assertEquals(quote, bookmarkDao.rows.value.single())
    }
}
