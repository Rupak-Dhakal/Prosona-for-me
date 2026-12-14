package app.dinle.data.repository

import app.dinle.data.db.BookmarkDao
import app.dinle.data.db.BookmarkEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * An in-memory bookmarks table. [updateLocations] is the interface's own body (Room wraps it in a transaction), so
 * tests exercise the real per-row update; [writes] records every write, to show what a remap touched.
 */
internal class FakeBookmarkDao(initial: List<BookmarkEntity> = emptyList()) : BookmarkDao {
    private var nextId: Long = 1
    val rows = MutableStateFlow(initial.map { it.copy(id = nextId++) })
    val writes = ArrayList<String>()

    override fun observeAll(): Flow<List<BookmarkEntity>> =
        rows.map { all -> all.sortedWith(compareByDescending<BookmarkEntity> { it.createdAtEpochMs }.thenByDescending { it.id }) }

    override fun observeForBook(bookId: String): Flow<List<BookmarkEntity>> =
        rows.map { all -> all.filter { it.bookId == bookId }.sortedWith(compareBy({ it.chapterIndex }, { it.charOffset }, { it.kind })) }

    override suspend fun find(bookId: String, chapterIndex: Int, sentenceIndex: Int, kind: String): BookmarkEntity? =
        rows.value.firstOrNull { it.bookId == bookId && it.chapterIndex == chapterIndex && it.sentenceIndex == sentenceIndex && it.kind == kind }

    override suspend fun get(id: Long): BookmarkEntity? = rows.value.firstOrNull { it.id == id }

    override suspend fun insert(bookmark: BookmarkEntity): Long {
        writes += "insert"
        val id = nextId++
        rows.value = rows.value + bookmark.copy(id = id)
        return id
    }

    override suspend fun update(bookmark: BookmarkEntity) {
        writes += "update"
        rows.value = rows.value.map { if (it.id == bookmark.id) bookmark else it }
    }

    override suspend fun delete(id: Long) {
        writes += "delete"
        rows.value = rows.value.filterNot { it.id == id }
    }

    override suspend fun forBook(bookId: String): List<BookmarkEntity> = rows.value.filter { it.bookId == bookId }.sortedBy { it.id }

    override suspend fun updateLocation(id: Long, chapterIndex: Int, sentenceIndex: Int, charOffset: Int) {
        writes += "updateLocation"
        rows.value = rows.value.map {
            if (it.id == id) it.copy(chapterIndex = chapterIndex, sentenceIndex = sentenceIndex, charOffset = charOffset) else it
        }
    }
}
