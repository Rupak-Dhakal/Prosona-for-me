package app.dinle.importer

import app.dinle.core.pdf.PdfDocumentInput
import app.dinle.core.pdf.PdfOutlineEntry
import app.dinle.core.pdf.PdfPageText
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfRejection
import app.dinle.data.db.BookDao
import app.dinle.data.db.BookEntity
import app.dinle.data.db.BookFileRow
import app.dinle.data.db.BookWithChapters
import app.dinle.data.db.ChapterEntity
import app.dinle.data.db.PositionDao
import app.dinle.data.db.PositionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The fake stands in for PdfBox-Android: the file's bytes name the document it "parses". */
class FakePdfReader(private val documents: Map<String, PdfDocumentInput>) : PdfDocumentReader {
    var reads = 0
        private set
    var renderCover = true
    val rejections = HashMap<String, PdfRejection>()

    private fun key(file: File) = file.readText(Charsets.ISO_8859_1)

    override fun read(file: File): PdfDocumentInput {
        reads++
        val key = key(file)
        rejections[key]?.let { throw PdfRejectedException(it) }
        return documents[key] ?: throw PdfRejectedException(PdfRejection.CORRUPTED)
    }

    override fun renderCover(file: File, target: File, maxPx: Int): Boolean {
        if (!renderCover) return false
        target.parentFile?.mkdirs()
        target.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        return true
    }
}

object PdfImportFixtures {
    /** Distinct "PDF" files: a real signature, then a tag the fake looks up. */
    fun pdfBytes(tag: String): ByteArray = "%PDF-1.7\n% $tag\n%%EOF\n".toByteArray(Charsets.ISO_8859_1)

    fun document(pages: Int, title: String? = "Paper Moon", outline: List<PdfOutlineEntry> = emptyList()) = PdfDocumentInput(
        title = title,
        author = "Ada Writer",
        languageTag = "en",
        pages = (0 until pages).map { i ->
            PdfPageText(i, "Page ${i + 1} begins with a sentence long enough to count as body text.\n\nIt ends here on page ${i + 1}.")
        },
        outline = outline,
    )

    /** A minimal valid EPUB 3 with one chapter. */
    fun epubBytes(sentence: String): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(
                ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED
                    size = mimetype.size.toLong()
                    crc = CRC32().apply { update(mimetype) }.value
                },
            )
            zip.write(mimetype)
            zip.closeEntry()
            val entries = linkedMapOf(
                "META-INF/container.xml" to """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>""",
                "content.opf" to """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="uid" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>Epub Book</dc:title><dc:language>en</dc:language></metadata>
  <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest>
  <spine><itemref idref="c1"/></spine>
</package>""",
                "c1.xhtml" to """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>c1</title></head><body><p>$sentence</p></body></html>""",
            )
            for ((path, content) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}

/** Just enough of Room's books and chapters tables for the import pipeline. */
class InMemoryBookDao : BookDao {
    val books = LinkedHashMap<String, BookEntity>()
    val chapters = HashMap<String, List<ChapterEntity>>()
    private val changes = MutableStateFlow(0)

    private fun changed() {
        changes.value++
    }

    override fun observeAll(): Flow<List<BookWithChapters>> = changes.map { books.values.map { BookWithChapters(it, chapters[it.id].orEmpty()) } }
    override suspend fun get(id: String): BookWithChapters? = books[id]?.let { BookWithChapters(it, chapters[id].orEmpty()) }
    override suspend fun upsertBook(book: BookEntity) {
        books[book.id] = book
        changed()
    }
    override suspend fun upsertChapters(chapters: List<ChapterEntity>) {
        chapters.groupBy { it.bookId }.forEach { (id, list) -> this.chapters[id] = this.chapters[id].orEmpty() + list }
    }
    override suspend fun deleteChapters(bookId: String) {
        chapters.remove(bookId)
    }
    override suspend fun deleteSpeakerSpans(bookId: String) = Unit
    override suspend fun deleteDetectedCharacters(bookId: String) = Unit
    override suspend fun resetCastAnalysis(bookId: String) = Unit
    override suspend fun delete(id: String) {
        books.remove(id)
        chapters.remove(id)
        changed()
    }
    override suspend fun exists(id: String): Boolean = id in books
    override suspend fun updateLanguage(id: String, languageTag: String) {
        books[id] = books.getValue(id).copy(languageTag = languageTag)
    }
    override suspend fun updateStatus(id: String, status: String, finishedAt: Long?) {
        books[id] = books.getValue(id).copy(shelfStatus = status, finishedAtEpochMs = finishedAt)
    }
    override suspend fun booksNeedingHash(): List<BookFileRow> =
        books.values.filter { it.contentHash == null && !it.epubMissing }.map { BookFileRow(it.id, it.filePath) }
    override suspend fun setContentHash(id: String, hash: String) {
        books[id] = books.getValue(id).copy(contentHash = hash)
    }
    override suspend fun findByContentHash(hash: String): BookEntity? = books.values.firstOrNull { it.contentHash == hash }
    override suspend fun isEpubMissing(id: String): Boolean? = books[id]?.epubMissing
    override suspend fun updateRehydrated(
        id: String,
        filePath: String,
        coverPath: String?,
        textVersion: Int,
        estimatedChars: Long,
        contentHash: String,
    ) {
        books[id] = books.getValue(id).copy(
            filePath = filePath,
            coverPath = coverPath,
            textVersion = textVersion,
            estimatedChars = estimatedChars,
            contentHash = contentHash,
            epubMissing = false,
        )
        changed()
    }
}

/** Positions are not exercised here: no book in these tests has a saved place. */
class NoPositionsDao : PositionDao {
    val saved = ArrayList<PositionEntity>()
    override fun observe(bookId: String): Flow<PositionEntity?> = flowOf(saved.lastOrNull { it.bookId == bookId })
    override fun observeAll(): Flow<List<PositionEntity>> = flowOf(saved.toList())
    override suspend fun upsert(position: PositionEntity) {
        saved += position
    }
}
