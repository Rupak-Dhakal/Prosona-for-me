package app.dinle.data.repository

import app.dinle.core.model.BookId
import app.dinle.data.db.BookmarkDao
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.db.BookmarkKind
import app.dinle.data.db.BookmarkLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The sentence a bookmark or quote is saved on, as the reader knows it (v1.2 spec §2.1). */
data class SentenceTarget(
    val bookId: BookId,
    val bookTitle: String,
    val chapterIndex: Int,
    val sentenceIndex: Int,
    /** Start of the sentence in ChapterText.text; what a jump uses. */
    val charOffset: Int,
    val chapterTitle: String?,
    val sentenceText: String,
)

/**
 * Bookmarks and quotes (v1.2 spec §2.1). One BOOKMARK and one QUOTE at most per sentence: saving again updates the
 * existing row. Notes are trimmed, capped at [NOTE_MAX_CHARS] and stored as null when blank.
 */
class BookmarkRepository(private val dao: BookmarkDao, private val clock: () -> Long = System::currentTimeMillis) {
    /** Check-then-write is serialised, so two quick taps cannot save the same sentence twice. */
    private val lock = Mutex()

    /** Everything, newest first (the Journal's archive). */
    fun observeAll(): Flow<List<BookmarkEntity>> = dao.observeAll()

    /** One book's, in reading order. */
    fun observeForBook(bookId: BookId): Flow<List<BookmarkEntity>> = dao.observeForBook(bookId.value)

    /** Adds a bookmark on [target], or removes the one there. Returns true when one was added. */
    suspend fun toggleBookmark(target: SentenceTarget): Boolean = lock.withLock {
        val existing = dao.find(target.bookId.value, target.chapterIndex, target.sentenceIndex, BookmarkKind.BOOKMARK)
        if (existing != null) {
            dao.delete(existing.id)
            false
        } else {
            dao.insert(newRow(target, BookmarkKind.BOOKMARK, note = null))
            true
        }
    }

    /** Saves [target] as a quote with [note], or updates the note of the quote already there. Returns its id. */
    suspend fun saveQuote(target: SentenceTarget, note: String?): Long = lock.withLock {
        val existing = dao.find(target.bookId.value, target.chapterIndex, target.sentenceIndex, BookmarkKind.QUOTE)
        if (existing != null) {
            dao.update(existing.copy(note = cleanNote(note), updatedAtEpochMs = clock()))
            existing.id
        } else {
            dao.insert(newRow(target, BookmarkKind.QUOTE, cleanNote(note)))
        }
    }

    /** Edits the note of any row (a quote of a removed book too). */
    suspend fun updateNote(id: Long, note: String?) = lock.withLock {
        val row = dao.get(id) ?: return@withLock
        dao.update(row.copy(note = cleanNote(note), updatedAtEpochMs = clock()))
    }

    suspend fun delete(id: Long) = lock.withLock { dao.delete(id) }

    /** v1.6.2: every row of [bookId] (bookmarks and quotes), for remapping after a re-index. */
    suspend fun forBook(bookId: BookId): List<BookmarkEntity> = dao.forBook(bookId.value)

    /**
     * v1.6.2: moves rows onto re-indexed text in one transaction. Only chapterIndex, sentenceIndex and charOffset
     * change; notes, sentence text, kind and timestamps stay exactly as they were.
     */
    suspend fun updateLocations(moves: List<BookmarkLocation>) {
        if (moves.isEmpty()) return
        lock.withLock { dao.updateLocations(moves) }
    }

    private fun newRow(target: SentenceTarget, kind: String, note: String?): BookmarkEntity {
        val now = clock()
        return BookmarkEntity(
            bookId = target.bookId.value,
            // Non-empty (spec §2.1): the Journal still needs a heading after the book is gone.
            bookTitleSnapshot = target.bookTitle.trim().ifEmpty { target.bookId.value },
            chapterIndex = target.chapterIndex,
            sentenceIndex = target.sentenceIndex,
            charOffset = target.charOffset,
            chapterTitleSnapshot = target.chapterTitle?.trim()?.takeIf { it.isNotEmpty() },
            sentenceText = target.sentenceText.trim(),
            kind = kind,
            note = note,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
    }

    companion object {
        /** Soft limit for a note (spec §2.1); the editor shows a counter, the repository enforces it. */
        const val NOTE_MAX_CHARS: Int = 500

        fun cleanNote(note: String?): String? = note?.trim()?.take(NOTE_MAX_CHARS)?.trim()?.takeIf { it.isNotEmpty() }
    }
}
