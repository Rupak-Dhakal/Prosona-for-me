package app.dinle.data.cast

import android.util.Log
import app.dinle.core.cast.BookCastAnalyzer
import app.dinle.core.epub.DramaMarkup
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * v1.5.0 spec §3.2: analyses the voice cast of every linked book whose stored analysis is older than the analyzer,
 * like ContentHashBackfill: one book at a time under a mutex, failures logged and skipped. It runs on [dispatcher]
 * (Default: pure CPU over chapter text) and, between chapters, waits while [busy] (playback preparing, buffering or
 * playing) so it never competes with synthesis for the CPU. [analyzeNow] is the Voice cast screen's "now, please":
 * it skips that wait, for itself and for a background pass it finds in progress.
 */
class CastAnalysisBackfill(
    private val cast: CastRepository,
    private val findBook: suspend (BookId) -> Book?,
    /** Chapter text without filling the reader's cache (ChapterTextCache.read). */
    private val chapterText: suspend (Book, Int) -> ChapterText,
    /** The chapter's play markup, if it has any (ChapterTextCache.dramaMarkup). */
    private val dramaMarkup: suspend (Book, Int) -> DramaMarkup?,
    /** The narrator voice auto-casting avoids: a book's narrator lock, else the default Quality voice. */
    private val defaultVoice: suspend (BookLanguage) -> Int,
    private val busy: () -> Boolean,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val busyPollMs: Long = BUSY_POLL_MS,
) {
    private val mutex = Mutex()
    private val urgent = AtomicInteger(0)

    /** Analyses every book that needs it; returns how many were written. */
    suspend fun run(): Int {
        var done = 0
        for (id in cast.booksNeedingAnalysis()) {
            if (mutex.withLock { analyze(id, onlyIfStale = true) }) done++
        }
        return done
    }

    /** Analyses [bookId] now if its stored analysis is stale; true when one was written. */
    suspend fun analyzeNow(bookId: BookId): Boolean {
        urgent.incrementAndGet()
        try {
            return mutex.withLock { analyze(bookId, onlyIfStale = true) }
        } finally {
            urgent.decrementAndGet()
        }
    }

    private suspend fun analyze(bookId: BookId, onlyIfStale: Boolean): Boolean {
        if (onlyIfStale && cast.cast(bookId)?.analyzed != false) return false
        return try {
            val book = findBook(bookId) ?: return false
            val analysis = withContext(dispatcher) {
                val analyzer = BookCastAnalyzer(book.language)
                for (i in book.chapters.indices) {
                    waitWhileBusy()
                    analyzer.add(chapterText(book, i), dramaMarkup(book, i))
                }
                analyzer.finish()
            }
            val narrator = cast.narratorLock(bookId) ?: defaultVoice(book.language)
            cast.writeAnalysis(bookId, analysis, narrator)
            Log.i(TAG, "cast of ${bookId.value}: ${analysis.style ?: "none"}, ${analysis.characters.size} characters")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "cast analysis of ${bookId.value} failed; skipped", e)
            false
        }
    }

    private suspend fun waitWhileBusy() {
        while (urgent.get() == 0 && busy()) delay(busyPollMs)
    }

    private companion object {
        const val TAG = "CastAnalysisBackfill"
        const val BUSY_POLL_MS = 2_000L
    }
}
