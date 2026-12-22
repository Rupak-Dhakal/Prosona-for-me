package app.dinle.importer

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.graphics.scale
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupFormat
import app.dinle.core.backup.BackupOffsetTranslator
import app.dinle.core.backup.Sha256
import app.dinle.core.backup.TranslationTarget
import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.EpubArchive
import app.dinle.core.format.BookFormat
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.model.ReadingPosition
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfRejection
import app.dinle.core.text.OffsetRemapper
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.PositionRepository
import app.dinle.data.db.BookmarkLocation
import app.dinle.data.repository.BookmarkRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

sealed interface ImportResult {
    data class Imported(val id: BookId) : ImportResult
    /** v1.3 spec §3.3: the EPUB of a pending (restored) book; its row, position, shelves, quotes and rules are kept. */
    data class Rehydrated(val id: BookId) : ImportResult
    data class Duplicate(val id: BookId) : ImportResult
    data class Failed(val reason: String) : ImportResult

    /** v1.6: a PDF that cannot become a book (encrypted, corrupted, scanned); each reason has its own message. */
    data class Rejected(val reason: PdfRejection) : ImportResult
}

/** v1.3 spec §4.2: outcome of linking a chosen EPUB to one pending book. */
sealed interface LinkResult {
    data class Linked(val id: BookId) : LinkResult
    /** The file is not this book's EPUB; nothing changed. */
    data object Mismatch : LinkResult
    data class Failed(val reason: String) : LinkResult
}

/**
 * SAF uri → app-private copy → index → Room (Phase 2 › Files). The copy is hashed while it streams, so a
 * re-import of the same bytes is detected without reading the file twice. v1.3: the full hash is kept as the
 * book's contentHash, and the EPUB of a pending book (restored from a backup) fills that row in place.
 *
 * v1.6 spec §4.2: the one book import pipeline for both formats. The copy's magic bytes decide: a PDF is stored as
 * `<id>.pdf` and indexed by [pdf]; anything else is stored as `<id>.epub` and indexed as before. Dedupe, rehydration,
 * re-index and delete are the same for both.
 */
class EpubImporter(
    private val contentResolver: ContentResolver,
    private val booksDir: File,
    private val coversDir: File,
    private val books: BookRepository,
    private val positions: PositionRepository,
    private val cache: ChapterTextCache,
    /** v1.5.0 spec §3.2: a book got (new) text: an import, a rehydration or a re-index. Starts the cast backfill. */
    private val onTextChanged: (BookId) -> Unit = {},
    /** v1.6: indexes PDFs; null only in tests that never see one (a PDF is then a failed import). */
    private val pdf: PdfImporter? = null,
    /**
     * v1.6.2: bookmarks and quotes, moved with the reading position when a book's text is re-indexed. Null only in
     * tests that never re-index a book with saved marks.
     */
    private val bookmarks: BookmarkRepository? = null,
) {
    /** Serializes decide-then-write, so two imports of one EPUB cannot both insert or both rehydrate. */
    private val writeLock = Mutex()

    suspend fun import(uri: Uri): ImportResult {
        val name = withContext(Dispatchers.IO) { displayName(uri) }
        return importFrom(name) { contentResolver.openInputStream(uri) }
    }

    /**
     * [import] from any stream source; JVM tests cannot build a Uri. [displayName] titles a PDF that has no usable
     * title of its own.
     */
    internal suspend fun importFrom(displayName: String? = null, open: () -> InputStream?): ImportResult = withTmp { tmp ->
        unreadableAs(ImportResult::Failed) {
            val hash = copyHashing(open, tmp) ?: return@withTmp ImportResult.Failed(CANNOT_OPEN)
            val id = BookId(BackupFormat.bookIdFor(hash))
            writeLock.withLock {
                when (books.isEpubMissing(id)) {
                    false -> ImportResult.Duplicate(id)
                    true -> rehydrate(id, tmp, hash)?.let { ImportResult.Failed(it) } ?: ImportResult.Rehydrated(id)
                    null -> importNew(id, tmp, hash, displayName)
                }
            }
        }
    }

    /**
     * v1.3 spec §4.2 ("Select EPUB file to link"): the chosen file must be pending book [expected]'s EPUB; anything
     * else is [LinkResult.Mismatch] and changes nothing. A book that is already linked reports [LinkResult.Linked].
     */
    suspend fun linkPending(uri: Uri, expected: BookId): LinkResult = linkPendingFrom(expected) { contentResolver.openInputStream(uri) }

    /** [linkPending] from any stream source; JVM tests cannot build a Uri. */
    internal suspend fun linkPendingFrom(expected: BookId, open: () -> InputStream?): LinkResult = withTmp { tmp ->
        unreadableAs(LinkResult::Failed) {
            val hash = copyHashing(open, tmp) ?: return@withTmp LinkResult.Failed(CANNOT_OPEN)
            if (BackupFormat.bookIdFor(hash) != expected.value) return@withTmp LinkResult.Mismatch
            writeLock.withLock {
                when (books.isEpubMissing(expected)) {
                    null -> LinkResult.Failed("no such book")
                    false -> LinkResult.Linked(expected)
                    true -> when (val reason = rehydrate(expected, tmp, hash)) {
                        null -> LinkResult.Linked(expected)
                        HASH_MISMATCH -> LinkResult.Mismatch
                        else -> LinkResult.Failed(reason)
                    }
                }
            }
        }
    }

    /**
     * A document that cannot be read (permission revoked, file gone, storage unplugged mid-copy) or a disk that fills
     * up becomes a [failed] result, never an exception thrown into the caller's viewModelScope (an app crash). The
     * reason is fixed text: an exception's message can carry a path.
     */
    private inline fun <T> unreadableAs(failed: (String) -> T, block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        Log.w(TAG, "book file not readable", e)
        failed(CANNOT_OPEN)
    } catch (e: FileNotFoundException) {
        Log.w(TAG, "book file not found", e)
        failed(CANNOT_OPEN)
    } catch (e: IOException) {
        Log.w(TAG, "book file copy failed", e)
        failed(CANNOT_COPY)
    }

    /**
     * For restore: [file] is a staged EPUB whose SHA-256 the caller has verified to be [contentHash]. Moves (or
     * copies) it into the books directory and rehydrates the pending row with that hash's id. False when there is no
     * pending row for it or rehydration failed; [file] may then still exist and is the caller's to clean up.
     */
    suspend fun rehydrateFromFile(file: File, contentHash: String): Boolean = withContext(Dispatchers.IO) {
        // v1.6: [file] may be a staged EPUB or PDF; rehydrate() routes it by its bytes.
        booksDir.mkdirs()
        val id = BookId(BackupFormat.bookIdFor(contentHash))
        writeLock.withLock {
            books.isEpubMissing(id) == true && rehydrate(id, file, contentHash) == null
        }
    }

    /**
     * §3.1: if the text pipeline changed since indexing, re-index and move what the user saved onto the new text
     * ([planRemap]: the reading position, and since v1.6.2 every bookmark and quote). A pending book has no file and
     * is returned as it is.
     *
     * The row is stamped with [TEXT_PIPELINE_VERSION] only once every saved offset has moved and the position is on
     * disk: a remap that fails (or a process death mid-way) leaves the old version, so the next open re-indexes and
     * remaps from the old offsets again instead of keeping them as if they indexed the new text. Under [writeLock], so
     * a restore merging a backup's offsets ([mergeWithLocalOffsets]) never sees the book half re-indexed.
     */
    suspend fun reindexIfStale(book: Book): Book = withContext(Dispatchers.IO) {
        if (book.textVersion == TEXT_PIPELINE_VERSION) return@withContext book
        writeLock.withLock {
            // Read again under the lock: a concurrent open of the same book may have re-indexed it meanwhile.
            val current = books.book(book.id) ?: return@withLock book
            if (current.textVersion == TEXT_PIPELINE_VERSION) return@withLock current
            val path = books.filePath(book.id) ?: return@withLock current
            reindex(current, path, current.language)
        }
    }

    /** Indexes [current]'s file at [path] again as a [language] book and moves the saved offsets. Under [writeLock]. */
    private suspend fun reindex(current: Book, path: String, language: BookLanguage): Book {
        val file = File(path)
        val fresh = indexToBook(current.id, file, languageOverride = language, fallbackTitle = current.title)
        applyRemap(planRemap(current, fresh, file))
        books.upsert(fresh, path, books.addedAt(current.id) ?: System.currentTimeMillis())
        cache.invalidate(current.id)
        onTextChanged(current.id)
        return fresh
    }

    /**
     * v1.8.0: the reader corrects a book's language. To or from Hindi the display text itself changes (`TextCleaner` keeps
     * a Hindi book's joiners), so the book is re-indexed and its saved offsets move as in [reindexIfStale]; between any
     * other two languages only the segments differ and the text stays. A pending book has no text yet.
     */
    suspend fun setLanguage(id: BookId, language: BookLanguage): Unit = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val current = books.book(id) ?: return@withLock
            val path = books.filePath(id)?.takeIf { it.isNotEmpty() }
            if (path != null && changesText(current.language, language)) {
                try {
                    val _ = reindex(current, path, language)
                    return@withLock
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The file went bad since it was imported: the choice still counts, for its voice and its lists.
                    Log.w(TAG, "book not re-indexed for its new language", e)
                }
            }
            books.setLanguage(id, language)
            cache.invalidate(id)
        }
    }

    /**
     * v1.6.2: runs [merge] (the restore's merge transaction) on [data] with the offsets of every book this device has
     * already re-indexed by a newer pipeline than the backup's moved onto the local text first
     * ([BackupOffsetTranslator]), so the merge matches the backup's bookmarks with the remapped local rows and a newer
     * position lands on the local text. Under [writeLock]: no re-index can change a book's text between the
     * translation and the merge that relies on it.
     */
    suspend fun <T> mergeWithLocalOffsets(data: BackupData, merge: suspend (BackupData) -> T): T = withContext(Dispatchers.IO) {
        writeLock.withLock { merge(BackupOffsetTranslator.translate(data, translationTargets(data))) }
    }

    /** The present (not pending) local books whose pipeline is newer than [data]'s copy of them, by content hash. */
    private suspend fun translationTargets(data: BackupData): Map<String, TranslationTarget> {
        val targets = HashMap<String, TranslationTarget>()
        for (incoming in data.books) {
            if (incoming.contentHash in targets) continue
            val id = books.findByContentHash(incoming.contentHash) ?: continue
            if (books.isEpubMissing(id) != false) continue
            val local = books.book(id)?.takeIf { incoming.textVersion < it.textVersion } ?: continue
            val file = File(books.filePath(id) ?: continue)
            targets[incoming.contentHash] = TranslationTarget(local.textVersion, local.chapters.size) { index ->
                try {
                    chapterText(id, file, local.chapters[index], local.language)
                } catch (e: Exception) {
                    // The file went bad since it was indexed: this book's offsets stay the backup's, the restore goes on.
                    Log.w(TAG, "chapter unreadable; backup offsets kept as they are", e)
                    null
                }
            }
        }
        return targets
    }

    /** Also for a pending book: it has no EPUB (filePath ""), so only the row and any cover go. */
    suspend fun delete(id: BookId) = withContext(Dispatchers.IO) {
        val path = books.filePath(id)
        books.delete(id)
        cache.invalidate(id)
        path?.takeIf { it.isNotEmpty() }?.let { File(it).delete() }
        coverFile(id).delete()
        pdf?.deleteDerived(id)
    }

    private suspend fun <T> withTmp(block: suspend (File) -> T): T = withContext(Dispatchers.IO) {
        booksDir.mkdirs()
        val tmp = File(booksDir, "import-${UUID.randomUUID()}.tmp")
        try {
            block(tmp)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun importNew(id: BookId, tmp: File, hash: String, displayName: String?): ImportResult {
        val target = bookFile(id, tmp)
        moveInto(tmp, target)
        val book = try {
            indexToBook(id, target, languageOverride = null, fallbackTitle = displayName)
        } catch (e: PdfRejectedException) {
            target.delete()
            pdf?.deleteDerived(id)
            return ImportResult.Rejected(e.reason)
        } catch (e: Exception) {
            target.delete()
            pdf?.deleteDerived(id)
            return ImportResult.Failed(e.message ?: e.javaClass.simpleName)
        }
        books.upsert(book, target.path, System.currentTimeMillis(), contentHash = hash)
        onTextChanged(id)
        return ImportResult.Imported(id)
    }

    /**
     * v1.3 spec §3.3, in-place rehydration of pending book [id] from [source], whose SHA-256 is [hash]. Only the
     * file-derived columns change; the id, the user's title, language and shelf state, and everything keyed on the id
     * stay. A saved position from an older text pipeline is remapped onto the fresh chapters. Null on success,
     * otherwise the reason ([HASH_MISMATCH] when the row's stored hash names other bytes).
     */
    private suspend fun rehydrate(id: BookId, source: File, hash: String): String? {
        val pending = books.book(id) ?: return "no such book"
        books.contentHash(id)?.let { stored -> if (stored != hash) return HASH_MISMATCH }
        val target = bookFile(id, source)
        moveInto(source, target)
        val fresh = try {
            indexToBook(id, target, languageOverride = pending.language, fallbackTitle = pending.title)
        } catch (e: PdfRejectedException) {
            target.delete()
            pdf?.deleteDerived(id)
            return "pdf ${e.reason.name.lowercase()}"
        } catch (e: Exception) {
            target.delete()
            pdf?.deleteDerived(id)
            return e.message ?: e.javaClass.simpleName
        }
        // Same pipeline: the backup's offsets index the very text just indexed, so they stay as they are. Without the
        // backup's chapter skeleton the old lengths are unknown, and the offsets are left alone rather than guessed.
        // As in reindexIfStale, the offsets move before the row states the new version.
        if (pending.textVersion != TEXT_PIPELINE_VERSION && pending.chapters.isNotEmpty()) {
            val moves = try {
                planRemap(pending, fresh, target)
            } catch (e: Exception) {
                target.delete()
                pdf?.deleteDerived(id)
                return e.message ?: e.javaClass.simpleName
            }
            applyRemap(moves)
        }
        books.rehydrate(fresh, target.path, hash)
        cache.invalidate(id)
        onTextChanged(id)
        return null
    }

    /** v1.6: `<id>.pdf` when [source]'s bytes say PDF, else `<id>.epub` (every book before v1.6). */
    private fun bookFile(id: BookId, source: File): File {
        val format = BookFormat.sniff(source) ?: BookFormat.EPUB
        return File(booksDir, "${id.value}.${format.extension}")
    }

    /** Rename when both are on one file system (the usual case), else copy; [source] stays the caller's to delete. */
    private fun moveInto(source: File, target: File) {
        if (source.canonicalPath == target.canonicalPath) return
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
        }
    }

    /** Where [planRemap] moves the saved offsets: the new position (null: unchanged) and the bookmarks that move. */
    private class SavedMoves(val position: ReadingPosition?, val bookmarks: List<BookmarkLocation>)

    /**
     * Where the offsets saved against [before]'s text land on [after], just indexed from [file] ([OffsetRemapper]): the
     * reading position proportionally, each bookmark and quote by its sentence text first. A location whose chapter is
     * gone clamps into the new chapter list. Each affected chapter is assembled at most once per pass, however many
     * marks it holds. Only reads: everything that can fail (assembling the text) happens before [applyRemap] writes.
     */
    private suspend fun planRemap(before: Book, after: Book, file: File): SavedMoves {
        val count = after.chapters.size
        if (count == 0) return SavedMoves(null, emptyList())
        val texts = HashMap<Int, ChapterText>()
        fun freshText(index: Int): ChapterText =
            texts.getOrPut(index) { chapterText(after.id, file, after.chapters[index], after.language) }
        fun oldLength(index: Int): Int = before.chapters.getOrNull(index)?.charCount ?: 0

        val position = positions.observe(after.id).first()?.let { old ->
            val chapter = OffsetRemapper.clampChapter(old.chapterIndex, count) ?: return@let null
            val offset = OffsetRemapper.remapPosition(old.charOffset, oldLength(old.chapterIndex), freshText(chapter))
            old.copy(chapterIndex = chapter, charOffset = offset).takeIf { chapter != old.chapterIndex || offset != old.charOffset }
        }

        val marks = bookmarks?.forBook(after.id).orEmpty().mapNotNull { row ->
            val chapter = OffsetRemapper.clampChapter(row.chapterIndex, count) ?: return@mapNotNull null
            val loc = OffsetRemapper.remapBookmark(row.sentenceText, row.charOffset, oldLength(row.chapterIndex), freshText(chapter))
            BookmarkLocation(row.id, chapter, loc.sentenceIndex, loc.charOffset).takeIf {
                it.chapterIndex != row.chapterIndex || it.sentenceIndex != row.sentenceIndex || it.charOffset != row.charOffset
            }
        }
        return SavedMoves(position, marks)
    }

    /**
     * Writes [moves]; the position is on disk when this returns ([PositionRepository.saveNow] alone only schedules the
     * write). Only locations move: notes, sentence texts, kinds and timestamps are never written here.
     */
    private suspend fun applyRemap(moves: SavedMoves) {
        moves.position?.let {
            positions.saveNow(it)
            positions.flush()
        }
        bookmarks?.updateLocations(moves.bookmarks)
    }

    /** The chapter's text from the stored file, whichever format it is. */
    private fun chapterText(id: BookId, file: File, chapter: Chapter, language: BookLanguage): ChapterText =
        when (BookFormat.ofStoredFile(file)) {
            BookFormat.PDF -> requirePdf().chapterText(id, file, chapter, language)
            BookFormat.EPUB -> BookIndexer.chapterText(file, chapter, language)
        }

    private fun requirePdf(): PdfImporter = pdf ?: throw IllegalStateException("PDF import is not available")

    private fun indexToBook(id: BookId, file: File, languageOverride: BookLanguage?, fallbackTitle: String?): Book {
        if (BookFormat.ofStoredFile(file) == BookFormat.PDF) return requirePdf().index(id, file, languageOverride, fallbackTitle)
        val indexed = BookIndexer.index(file, languageOverride)
        return Book(
            id = id,
            title = indexed.title,
            author = indexed.author,
            language = languageOverride ?: indexed.language ?: BookLanguage.EN,
            chapters = indexed.chapters,
            coverPath = indexed.coverHref?.let { writeThumbnail(file, it, id) },
            textVersion = TEXT_PIPELINE_VERSION,
        )
    }

    /**
     * Copies what [open] yields to [target] and returns the full SHA-256 (64 lowercase hex) of the bytes, the book's
     * contentHash. Its first 16 chars are the BookId (PLAN §2.2).
     */
    private fun copyHashing(open: () -> InputStream?, target: File): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = open() ?: return null
        input.use { inp ->
            target.outputStream().buffered().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
        return Sha256.toHex(digest.digest())
    }

    /** Max 400 px on the long side, JPEG. Decoded with inSampleSize first so a huge cover never sits in memory. */
    private fun writeThumbnail(epub: File, coverHref: String, id: BookId): String? {
        val bytes = EpubArchive(epub).use { it.readBytes(coverHref) } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val longSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longSide <= 0) return null
        var sample = 1
        while (longSide / (sample * 2) >= THUMB_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val scale = minOf(1f, THUMB_PX.toFloat() / maxOf(decoded.width, decoded.height))
        val thumb = if (scale < 1f) {
            decoded.scale((decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1))
        } else decoded
        coversDir.mkdirs()
        val out = coverFile(id)
        out.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        if (thumb !== decoded) thumb.recycle()
        decoded.recycle()
        return out.path
    }

    private fun coverFile(id: BookId) = File(coversDir, "${id.value}.jpg")

    /** The picked document's name (for a PDF without a title); null when the provider will not say. */
    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    } catch (e: Exception) {
        // Only a title hint: a provider that refuses the query still lets the import go on.
        Log.w(TAG, "display name unavailable", e)
        null
    }

    companion object {
        /** Whether a book reads as other display text in [to] than in [from], and so has to be indexed again. */
        fun changesText(from: BookLanguage, to: BookLanguage): Boolean =
            LanguageProfile.of(from).devanagari != LanguageProfile.of(to).devanagari ||
                LanguageProfile.of(from).arabicScript != LanguageProfile.of(to).arabicScript

        private const val TAG = "EpubImporter"
        private const val THUMB_PX = 400

        /** Failure reasons shown inside library_import_failed. */
        private const val CANNOT_OPEN = "cannot open file"
        private const val CANNOT_COPY = "cannot copy file"

        /** rehydrate()'s reason when the pending row's stored hash is not the file's. */
        private const val HASH_MISMATCH = "content hash mismatch"
    }
}
