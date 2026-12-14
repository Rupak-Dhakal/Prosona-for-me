package app.dinle.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** v1.2: bookmarks and quotes, newest first. */
@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY createdAtEpochMs DESC, id DESC")
    fun observeAll(): Flow<List<BookmarkEntity>>

    /** One book's, in reading order (the reader's Bookmarks tab and its margin marks). */
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex, charOffset, kind")
    fun observeForBook(bookId: String): Flow<List<BookmarkEntity>>

    @Query(
        "SELECT * FROM bookmarks WHERE bookId = :bookId AND chapterIndex = :chapterIndex " +
            "AND sentenceIndex = :sentenceIndex AND kind = :kind LIMIT 1",
    )
    suspend fun find(bookId: String, chapterIndex: Int, sentenceIndex: Int, kind: String): BookmarkEntity?

    @Query("SELECT * FROM bookmarks WHERE id = :id")
    suspend fun get(id: Long): BookmarkEntity?

    @Insert
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Update
    suspend fun update(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    /** v1.6.2: one book's rows, any kind, for remapping after a re-index. */
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY id")
    suspend fun forBook(bookId: String): List<BookmarkEntity>

    /**
     * v1.6.2: moves a row onto re-indexed text. Only the location columns: the note, the sentence text, the kind and
     * both timestamps are the user's (a re-index is not an edit, and backup merges compare updatedAtEpochMs).
     */
    @Query("UPDATE bookmarks SET chapterIndex = :chapterIndex, sentenceIndex = :sentenceIndex, charOffset = :charOffset WHERE id = :id")
    suspend fun updateLocation(id: Long, chapterIndex: Int, sentenceIndex: Int, charOffset: Int)

    /** All of one remap pass in one transaction: a book's marks never show half old, half new offsets. */
    @Transaction
    suspend fun updateLocations(moves: List<BookmarkLocation>) {
        for (m in moves) updateLocation(m.id, m.chapterIndex, m.sentenceIndex, m.charOffset)
    }
}

/** v1.6.2: where bookmark row [id] lands after a re-index. */
data class BookmarkLocation(val id: Long, val chapterIndex: Int, val sentenceIndex: Int, val charOffset: Int)

/** v1.2: pronunciation rules, global and per book. */
@Dao
interface PronunciationRuleDao {
    @Query("SELECT * FROM pronunciation_rules ORDER BY createdAtEpochMs, id")
    fun observeAll(): Flow<List<PronunciationRuleEntity>>

    @Query("SELECT * FROM pronunciation_rules")
    suspend fun all(): List<PronunciationRuleEntity>

    @Insert
    suspend fun insert(rule: PronunciationRuleEntity): Long

    @Update
    suspend fun update(rule: PronunciationRuleEntity)

    @Query("UPDATE pronunciation_rules SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("DELETE FROM pronunciation_rules WHERE id = :id")
    suspend fun delete(id: Long)

    /** v1.4.1: the global rules (no book) of one language, "tr" or "en". */
    @Query("SELECT * FROM pronunciation_rules WHERE bookId IS NULL AND language = :language")
    suspend fun globalRules(language: String): List<PronunciationRuleEntity>

    @Insert
    suspend fun insertAll(rules: List<PronunciationRuleEntity>): List<Long>

    /**
     * v1.4.1 §3.3: inserts the [candidates] (global rules of [language]) whose [key] no global rule of that language
     * has yet, in one transaction, and returns how many it inserted. Existing rows are never changed.
     */
    @Transaction
    suspend fun insertMissingGlobal(language: String, candidates: List<PronunciationRuleEntity>, key: (String) -> String): Int {
        val present = globalRules(language).mapTo(HashSet()) { key(it.sourceText) }
        val missing = candidates.filter { present.add(key(it.sourceText)) }
        if (missing.isNotEmpty()) insertAll(missing)
        return missing.size
    }
}
