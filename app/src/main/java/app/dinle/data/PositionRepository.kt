package app.dinle.data

import android.database.sqlite.SQLiteConstraintException
import android.util.Log
import app.dinle.core.model.BookId
import app.dinle.core.model.ReadingPosition
import app.dinle.data.db.PositionDao
import app.dinle.data.db.toEntity
import app.dinle.data.db.toPosition
import app.dinle.playback.PositionWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Positions change every segment during playback; writing each one would churn the disk.
 * [save] keeps only the latest and writes it after [debounceMillis]; [flush] writes it now
 * (call on pause, stop and app background).
 */
class PositionRepository(
    private val dao: PositionDao,
    private val scope: CoroutineScope,
    private val debounceMillis: Long = DEFAULT_DEBOUNCE_MS,
) : PositionWriter {
    private val lock = Any()
    private var pending: ReadingPosition? = null
    private var pendingWrite: Job? = null

    /** Held while a taken position is written, so [flush] returns only once a write already under way has landed. */
    private val writing = Mutex()

    fun observe(bookId: BookId): Flow<ReadingPosition?> = dao.observe(bookId.value).map { it?.toPosition() }

    fun observeAll(): Flow<Map<BookId, ReadingPosition>> =
        dao.observeAll().map { rows -> rows.map { it.toPosition() }.associateBy { it.bookId } }

    override fun save(position: ReadingPosition) {
        synchronized(lock) {
            pending = position
            pendingWrite?.cancel()
            pendingWrite = scope.launch {
                delay(debounceMillis)
                flush()
            }
        }
    }

    /** Writes without the debounce (MANUAL scroll-idle and JUMP writes are already settled). */
    fun saveNow(position: ReadingPosition) {
        synchronized(lock) {
            pending = position
            pendingWrite?.cancel()
            pendingWrite = scope.launch { flush() }
        }
    }

    override suspend fun flush() {
        writing.withLock { writeTaken() }
    }

    private suspend fun writeTaken() {
        // Taken under [writing]: when [saveNow]'s job has already taken the place and is still writing it, this call
        // waits for that write instead of finding nothing pending and returning before the place is on disk.
        val position = synchronized(lock) { pending.also { pending = null } } ?: return
        // Once taken from `pending`, the write must finish even if a newer save cancels this job.
        withContext(NonCancellable) {
            try {
                dao.upsert(position.toEntity())
            } catch (e: SQLiteConstraintException) {
                // The book was deleted after this place was taken (its foreign key is gone): nothing to keep it for,
                // and the exception must not escape into the app scope the debounced write runs in.
                Log.w(TAG, "place for a deleted book dropped")
            }
        }
    }

    companion object {
        private const val TAG = "PositionRepository"
        const val DEFAULT_DEBOUNCE_MS: Long = 2_000
    }
}
