package app.dinle.importer

import android.util.Log
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.core.epub.BookIndexer
import app.dinle.core.pdf.PdfChapterBuilder
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfTextStore
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * v1.6 spec §4.2: the PDF half of book import. [EpubImporter] owns the format-independent pipeline (SAF copy, SHA-256
 * contentHash, dedupe, pending-book rehydration, re-index, delete) and calls this for a file whose bytes say PDF.
 *
 * Indexing runs [reader] once, builds chapters in :core and caches the cleaned blocks in [textDir] (spec §3.4), so a
 * chapter load reads a small text file instead of re-parsing the PDF. The cache is derived data: rebuilt from the PDF
 * whenever it is missing or from another pipeline version.
 */
class PdfImporter(
    private val reader: PdfDocumentReader,
    private val textDir: File,
    private val coversDir: File,
) {
    /**
     * The last book's decoded blocks. Cast analysis and whole-book search read every chapter in turn; without this
     * each chapter load would decode the whole book's text again. One book's blocks are about its text size.
     */
    private var memo: Pair<BookId, List<List<RawBlock>>>? = null
    private val memoLock = Any()

    /**
     * [file] (a stored `<id>.pdf`) as a book. [fallbackTitle] is the picked file's display name. Throws
     * [PdfRejectedException] for an encrypted, corrupted or scanned document; nothing is left behind then.
     */
    fun index(id: BookId, file: File, languageOverride: BookLanguage?, fallbackTitle: String?): Book {
        val pdf = PdfChapterBuilder.build(reader.read(file), fallbackTitle, languageOverride)
        writeStore(id, pdf.blocks)
        val cover = coverFile(id).takeIf { reader.renderCover(file, it, THUMB_PX) && it.isFile }
        val indexed = pdf.indexed
        return Book(
            id = id,
            title = indexed.title,
            author = indexed.author,
            language = languageOverride ?: indexed.language ?: BookLanguage.EN,
            chapters = indexed.chapters,
            coverPath = cover?.path,
            textVersion = TEXT_PIPELINE_VERSION,
        )
    }

    /** Chapter [chapter] of PDF book [id] stored at [file]; assembled exactly as an EPUB chapter is. */
    fun chapterText(id: BookId, file: File, chapter: Chapter, language: BookLanguage): ChapterText {
        val blocks = synchronized(memoLock) { memo?.takeIf { it.first == id }?.second }
            ?: (readStore(id) ?: rebuildStore(id, file, language)).also { loaded -> synchronized(memoLock) { memo = id to loaded } }
        return BookIndexer.assemble(chapter.index, blocks.getOrNull(chapter.index).orEmpty(), language)
    }

    /** The derived text and the thumbnail; the PDF itself is the caller's. */
    fun deleteDerived(id: BookId) {
        forget(id)
        storeFile(id).delete()
        coverFile(id).delete()
    }

    private fun rebuildStore(id: BookId, file: File, language: BookLanguage): List<List<RawBlock>> {
        // Same bytes and language ⇒ same blocks: chapter boundaries and offsets match the ones stored in Room at import.
        val blocks = PdfChapterBuilder.build(reader.read(file), fallbackTitle = null, language).blocks
        try {
            writeStore(id, blocks)
        } catch (e: IOException) {
            Log.w(TAG, "PDF text cache not written; it is rebuilt on the next load", e)
        }
        return blocks
    }

    private fun readStore(id: BookId): List<List<RawBlock>>? = try {
        storeFile(id).takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let(PdfTextStore::decode)
    } catch (e: IOException) {
        null
    }

    /** Written beside, then renamed: two chapter loads rebuilding at once never see half a file. */
    private fun forget(id: BookId) {
        synchronized(memoLock) { if (memo?.first == id) memo = null }
    }

    private fun writeStore(id: BookId, blocks: List<List<RawBlock>>) {
        forget(id)
        textDir.mkdirs()
        val tmp = File(textDir, "${id.value}-${UUID.randomUUID()}.tmp")
        try {
            tmp.writeText(PdfTextStore.encode(blocks), Charsets.UTF_8)
            val target = storeFile(id)
            if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true)
        } finally {
            tmp.delete()
        }
    }

    private fun storeFile(id: BookId) = File(textDir, "${id.value}.txt")

    private fun coverFile(id: BookId) = File(coversDir, "${id.value}.jpg")

    private companion object {
        const val TAG = "PdfImporter"
        const val THUMB_PX = 400
    }
}
