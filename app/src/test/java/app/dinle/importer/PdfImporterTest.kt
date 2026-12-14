package app.dinle.importer

import android.content.ContentResolver
import app.dinle.core.backup.BackupArchiveReader
import app.dinle.core.backup.BackupArchiveWriter
import app.dinle.core.backup.BackupFormat
import app.dinle.core.backup.Sha256
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.core.pdf.PdfChapterBuilder
import app.dinle.core.pdf.PdfOutlineEntry
import app.dinle.core.pdf.PdfRejection
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.PositionRepository
import app.dinle.data.db.BookEntity
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v1.6 spec §4.2–§4.3: PDF import through the one book pipeline, its text cache, and mixed backup rehydration. */
class PdfImporterTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val paperMoon = PdfImportFixtures.pdfBytes("paper-moon")
    private val outlined = PdfImportFixtures.pdfBytes("outlined")
    private val untitled = PdfImportFixtures.pdfBytes("untitled")
    private val locked = PdfImportFixtures.pdfBytes("locked")
    private val scan = PdfImportFixtures.pdfBytes("scan")
    private val broken = PdfImportFixtures.pdfBytes("broken")

    private val reader = FakePdfReader(
        mapOf(
            String(paperMoon, Charsets.ISO_8859_1) to PdfImportFixtures.document(pages = 20),
            String(outlined, Charsets.ISO_8859_1) to PdfImportFixtures.document(
                pages = 6,
                outline = listOf(PdfOutlineEntry("Morning", 0, 0), PdfOutlineEntry("Evening", 3, 0)),
            ),
            String(untitled, Charsets.ISO_8859_1) to PdfImportFixtures.document(pages = 2, title = null),
            String(scan, Charsets.ISO_8859_1) to PdfImportFixtures.document(pages = 5).let { d ->
                d.copy(pages = d.pages.map { it.copy(text = "") })
            },
        ),
    ).apply { rejections[String(locked, Charsets.ISO_8859_1)] = PdfRejection.ENCRYPTED }

    private val dao = InMemoryBookDao()
    private val books = BookRepository(dao)
    private lateinit var booksDir: File
    private lateinit var textDir: File
    private lateinit var coversDir: File
    private lateinit var pdf: PdfImporter
    private lateinit var cache: ChapterTextCache
    private lateinit var importer: EpubImporter

    private fun setUp() {
        booksDir = tmp.newFolder("books")
        textDir = tmp.newFolder("pdftext")
        coversDir = tmp.newFolder("covers")
        pdf = PdfImporter(reader, textDir, coversDir)
        cache = ChapterTextCache(books, pdfText = pdf::chapterText)
        importer = EpubImporter(
            contentResolver = object : ContentResolver(null) {},
            booksDir = booksDir,
            coversDir = coversDir,
            books = books,
            positions = PositionRepository(NoPositionsDao(), GlobalScope),
            cache = cache,
            pdf = pdf,
        )
    }

    private fun idOf(bytes: ByteArray) = BookId(BackupFormat.bookIdFor(Sha256.hex(bytes)))

    @Test
    fun `a text PDF is imported as a book stored as id dot pdf with its content hash`() = runTest {
        setUp()
        val result = importer.importFrom("ignored.pdf") { paperMoon.inputStream() }
        val id = idOf(paperMoon)
        assertEquals(ImportResult.Imported(id), result)

        val row = dao.books.getValue(id.value)
        assertEquals(File(booksDir, "${id.value}.pdf").path, row.filePath)
        assertArrayEquals(paperMoon, File(row.filePath).readBytes())
        assertEquals(Sha256.hex(paperMoon), row.contentHash)
        assertEquals("Paper Moon", row.title)
        assertEquals("Ada Writer", row.author)
        assertEquals("en", row.languageTag)
        assertEquals(File(coversDir, "${id.value}.jpg").path, row.coverPath)

        val book = books.book(id)!!
        assertEquals(listOf("Pages 1–15", "Pages 16–20"), book.chapters.map { it.title })
        assertEquals(book.totalChars.toLong(), row.estimatedChars)
        assertTrue(File(textDir, "${id.value}.txt").isFile)
        assertEquals(listOf("${id.value}.pdf"), booksDir.list()!!.toList())
    }

    @Test
    fun `the same PDF bytes again are a duplicate`() = runTest {
        setUp()
        importer.importFrom { paperMoon.inputStream() }
        assertEquals(ImportResult.Duplicate(idOf(paperMoon)), importer.importFrom { paperMoon.inputStream() })
        assertEquals(1, dao.books.size)
    }

    @Test
    fun `an outline gives the chapters`() = runTest {
        setUp()
        importer.importFrom { outlined.inputStream() }
        assertEquals(listOf("Morning", "Evening"), books.book(idOf(outlined))!!.chapters.map { it.title })
    }

    @Test
    fun `a PDF without a title is named after the picked file`() = runTest {
        setUp()
        importer.importFrom("Field_Notes.pdf") { untitled.inputStream() }
        assertEquals("Field Notes", dao.books.getValue(idOf(untitled).value).title)
    }

    @Test
    fun `encrypted, scanned and corrupted PDFs are rejected and leave nothing behind`() = runTest {
        setUp()
        assertEquals(ImportResult.Rejected(PdfRejection.ENCRYPTED), importer.importFrom { locked.inputStream() })
        assertEquals(ImportResult.Rejected(PdfRejection.SCANNED_OR_EMPTY), importer.importFrom { scan.inputStream() })
        assertEquals(ImportResult.Rejected(PdfRejection.CORRUPTED), importer.importFrom { broken.inputStream() })
        assertTrue(dao.books.isEmpty())
        assertEquals(emptyList<String>(), booksDir.list()!!.toList())
        assertEquals(emptyList<String>(), textDir.list()!!.toList())
        assertEquals(emptyList<String>(), coversDir.list()!!.toList())
    }

    @Test
    fun `a page-one render failure means no thumbnail, not a failed import`() = runTest {
        setUp()
        reader.renderCover = false
        assertTrue(importer.importFrom { paperMoon.inputStream() } is ImportResult.Imported)
        assertNull(dao.books.getValue(idOf(paperMoon).value).coverPath)
    }

    @Test
    fun `chapter text comes from the cached blocks, matches the indexed lengths and survives a lost cache`() = runTest {
        setUp()
        importer.importFrom { paperMoon.inputStream() }
        val book = books.book(idOf(paperMoon))!!
        val readsAfterImport = reader.reads
        val expected = PdfChapterBuilder.build(PdfImportFixtures.document(pages = 20), null).chapterText(1, BookLanguage.EN)

        val second = cache.read(book, 1)
        assertEquals(expected, second)
        assertEquals(book.chapters[1].charCount, second.text.length)
        assertEquals(readsAfterImport, reader.reads) // served from files/pdftext, PDFBox not run again

        // Every chapter of the book after the first load comes from memory, not even the text file.
        File(textDir, "${book.id.value}.txt").delete()
        assertEquals(book.chapters[0].charCount, cache.read(book, 0).text.length)
        assertEquals(readsAfterImport, reader.reads)

        // A new process with the text cache gone (cleared storage, an interrupted write) rebuilds it from the PDF.
        val fresh = freshProcessCache()
        assertEquals(expected, fresh.read(book, 1))
        assertEquals(readsAfterImport + 1, reader.reads)
        assertTrue(File(textDir, "${book.id.value}.txt").isFile)
    }

    /** What the app holds after a restart: nothing in memory, only the files. */
    private fun freshProcessCache(): ChapterTextCache = ChapterTextCache(books, pdfText = PdfImporter(reader, textDir, coversDir)::chapterText)

    @Test
    fun `a cache from another pipeline version is rebuilt`() = runTest {
        setUp()
        importer.importFrom { paperMoon.inputStream() }
        val book = books.book(idOf(paperMoon))!!
        val store = File(textDir, "${book.id.value}.txt")
        // v1.6.2: what v1.6.0–v1.6.1 wrote (pipeline 1) is stale for pipeline 2 and rebuilt from the PDF.
        store.writeText(store.readText().replace("pipeline $TEXT_PIPELINE_VERSION", "pipeline 1"))
        val reads = reader.reads
        assertEquals(book.chapters[0].charCount, freshProcessCache().read(book, 0).text.length)
        assertEquals(reads + 1, reader.reads)
        assertTrue(store.readText().contains("pipeline $TEXT_PIPELINE_VERSION"))
        assertFalse(store.readText().contains("pipeline 1\n"))
    }

    @Test
    fun `deleting a PDF book removes the file, its text cache and its thumbnail`() = runTest {
        setUp()
        importer.importFrom { paperMoon.inputStream() }
        val id = idOf(paperMoon)
        importer.delete(id)
        assertTrue(dao.books.isEmpty())
        assertEquals(emptyList<String>(), booksDir.list()!!.toList())
        assertEquals(emptyList<String>(), textDir.list()!!.toList())
        assertEquals(emptyList<String>(), coversDir.list()!!.toList())
    }

    @Test
    fun `an EPUB still imports as id dot epub next to PDFs`() = runTest {
        setUp()
        val epub = PdfImportFixtures.epubBytes("An EPUB sentence that stays an EPUB.")
        importer.importFrom { paperMoon.inputStream() }
        val result = importer.importFrom { epub.inputStream() }
        val id = idOf(epub)
        assertEquals(ImportResult.Imported(id), result)
        assertEquals(File(booksDir, "${id.value}.epub").path, dao.books.getValue(id.value).filePath)
        val book = books.book(id)!!
        assertEquals("An EPUB sentence that stays an EPUB.", cache.read(book, 0).text)
    }

    @Test
    fun `a mixed EPUB and PDF backup rehydrates each pending book from its staged file`() = runTest {
        setUp()
        val epub = PdfImportFixtures.epubBytes("Restored from the archive.")
        val epubHash = Sha256.hex(epub)
        val pdfHash = Sha256.hex(paperMoon)
        // What PlanApplier inserts for a book restored without its file: the user's title, no file yet.
        for ((hash, title) in listOf(epubHash to "My EPUB", pdfHash to "My PDF")) {
            dao.upsertBook(
                BookEntity(
                    id = BackupFormat.bookIdFor(hash), title = title, author = null, languageTag = "en", coverPath = null,
                    textVersion = 1, filePath = "", addedAtMillis = 1L, contentHash = hash, epubMissing = true,
                ),
            )
        }
        // The files travel through a real .prosona.zip, as an export and a restore would carry them.
        val sources = listOf(epubHash to tmp.newFile("a").apply { writeBytes(epub) }, pdfHash to tmp.newFile("b").apply { writeBytes(paperMoon) })
        val zip = tmp.newFile("backup.prosona.zip")
        zip.outputStream().use { BackupArchiveWriter.write(it, "{}", sources) }
        val staged = zip.inputStream().use { BackupArchiveReader.read(it, tmp.newFolder("staging")) }

        for ((hash, file) in staged.epubs) assertTrue(file.name, importer.rehydrateFromFile(file, hash))

        val epubRow = dao.books.getValue(BackupFormat.bookIdFor(epubHash))
        val pdfRow = dao.books.getValue(BackupFormat.bookIdFor(pdfHash))
        assertFalse(epubRow.epubMissing)
        assertFalse(pdfRow.epubMissing)
        assertTrue(epubRow.filePath.endsWith(".epub"))
        assertTrue(pdfRow.filePath.endsWith(".pdf"))
        assertEquals("My PDF", pdfRow.title) // the user's title survives rehydration
        assertNotNull(pdfRow.coverPath)
        val pdfBook = books.book(BookId(pdfRow.id))!!
        assertEquals(listOf("Pages 1–15", "Pages 16–20"), pdfBook.chapters.map { it.title })
        assertEquals(pdfBook.chapters[0].charCount, cache.read(pdfBook, 0).text.length)
        assertEquals("Restored from the archive.", cache.read(books.book(BookId(epubRow.id))!!, 0).text)
    }

    @Test
    fun `a staged PDF for no pending book links nothing`() = runTest {
        setUp()
        val staged = tmp.newFile("x.pdf").apply { writeBytes(paperMoon) }
        assertFalse(importer.rehydrateFromFile(staged, Sha256.hex(paperMoon)))
        assertTrue(dao.books.isEmpty())
    }

    @Test
    fun `linking a pending PDF book to its file works like an EPUB`() = runTest {
        setUp()
        val hash = Sha256.hex(outlined)
        val id = BookId(BackupFormat.bookIdFor(hash))
        dao.upsertBook(
            BookEntity(
                id = id.value, title = "Pending", author = null, languageTag = "tr", coverPath = null,
                textVersion = 1, filePath = "", addedAtMillis = 1L, contentHash = hash, epubMissing = true,
            ),
        )
        assertEquals(LinkResult.Mismatch, importer.linkPendingFrom(id) { paperMoon.inputStream() })
        assertEquals(LinkResult.Linked(id), importer.linkPendingFrom(id) { outlined.inputStream() })
        val book = books.book(id)!!
        assertEquals(BookLanguage.TR, book.language) // the pending row's language is kept
        assertEquals(listOf("Morning", "Evening"), book.chapters.map { it.title })
    }
}
