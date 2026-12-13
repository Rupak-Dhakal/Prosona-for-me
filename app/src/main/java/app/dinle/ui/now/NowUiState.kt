package app.dinle.ui.now

import app.dinle.core.model.Book
import app.dinle.core.pdf.PdfRejection
import app.dinle.core.tts.PlaybackStatus
import app.dinle.domain.stats.RemainingTime
import app.dinle.domain.stats.StreakCalculator

/**
 * The Continue card. [playerStatus] is the player's status while it holds this book, else null.
 * [remaining] is null when the book's length is unknown.
 */
data class HeroItem(
    val book: Book,
    val chapterIndex: Int,
    val percent: Int,
    val remaining: RemainingTime?,
    val playerStatus: PlaybackStatus?,
)

/** One "On your desk" row. [started] false shows "New" instead of a percent. */
data class DeskItem(val book: Book, val percent: Int, val started: Boolean)

/** Today's ring and the streak line. */
data class GoalState(
    val todayMinutes: Int = 0,
    val goalMinutes: Int = StreakCalculator.DEFAULT_GOAL_MINUTES,
    val goalMet: Boolean = false,
    /** 0..1, for the ring's sweep. */
    val progress: Float = 0f,
    val streakDays: Int = 0,
    val streakQualifiedToday: Boolean = false,
)

/** A snackbar to show, resolved to text by the screen. */
sealed interface NowMessage {
    data object Duplicate : NowMessage
    /** [detail] is the EPUB parser's own (English) reason, wrapped in `library_import_failed`. */
    data class ImportFailed(val detail: String) : NowMessage

    /** v1.6: a PDF that cannot be read aloud (encrypted, corrupted, scanned), with its own message. */
    data class PdfRejected(val reason: PdfRejection) : NowMessage
}

data class NowUiState(
    val hero: HeroItem? = null,
    val goal: GoalState = GoalState(),
    val desk: List<DeskItem> = emptyList(),
    /** No books at all. False until the library has loaded, so the empty state never flashes. */
    val isEmpty: Boolean = false,
    val importing: Boolean = false,
    val message: NowMessage? = null,
    val hasVoices: Boolean = true,
    val dailyGoalMinutes: Int = StreakCalculator.DEFAULT_GOAL_MINUTES,
)
