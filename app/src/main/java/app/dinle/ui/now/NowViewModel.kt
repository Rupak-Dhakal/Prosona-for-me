package app.dinle.ui.now

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.ReadingPosition
import app.dinle.core.tts.PlaybackController
import app.dinle.core.tts.PlaybackState
import app.dinle.core.tts.PlaybackStatus
import app.dinle.data.BookRepository
import app.dinle.data.InstalledModel
import app.dinle.data.PositionRepository
import app.dinle.data.SettingsRepository
import app.dinle.data.repository.LibraryBook
import app.dinle.data.repository.ReadingStatsRepository
import app.dinle.domain.library.BookProgress
import app.dinle.domain.library.ShelfStatus
import app.dinle.domain.stats.RemainingTimeEstimator
import app.dinle.domain.stats.StreakSummary
import app.dinle.importer.EpubImporter
import app.dinle.importer.ImportResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

/** The Now tab ("Reading Desk"): what to pick up, today's goal and the next few books. */
class NowViewModel(
    books: BookRepository,
    memberships: Flow<Map<BookId, Set<Long>>>,
    positions: PositionRepository,
    stats: ReadingStatsRepository,
    private val settings: SettingsRepository,
    private val controller: PlaybackController,
    private val importer: EpubImporter,
    models: Flow<List<InstalledModel>>,
) : ViewModel() {
    private val importing = MutableStateFlow(false)
    private val message = MutableStateFlow<NowMessage?>(null)

    private val goalMinutes: Flow<Int> = settings.settings.map { it.dailyGoalMinutes }.distinctUntilChanged()
    private val speed: Flow<Float> = settings.settings.map { it.speed }.distinctUntilChanged()

    private val desk: Flow<DeskContent> = combine(
        books.observeLibrary(memberships),
        positions.observeAll(),
        controller.state,
        speed,
    ) { library, saved, player, rate ->
        // v1.3 spec §4.3: a pending book (EPUB not on the device) can be neither opened nor played, so the desk skips it.
        deskContent(library.filterNot { it.epubMissing }, saved, player, rate)
    }

    private val goal: Flow<GoalState> = combine(
        stats.observeStreak({ LocalDate.now() }, goalMinutes),
        goalMinutes,
    ) { streak, minutes -> goalState(streak, minutes) }

    private val chrome: Flow<Triple<Boolean, NowMessage?, Boolean>> = combine(
        importing,
        message,
        models.map { it.isNotEmpty() }.distinctUntilChanged(),
    ) { busy, msg, hasVoices -> Triple(busy, msg, hasVoices) }

    val state: StateFlow<NowUiState> = combine(desk, goal, goalMinutes, chrome) { content, g, minutes, (busy, msg, hasVoices) ->
        NowUiState(
            hero = content.hero,
            goal = g,
            desk = content.desk,
            isEmpty = content.isEmpty,
            importing = busy,
            message = msg,
            hasVoices = hasVoices,
            dailyGoalMinutes = minutes,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NowUiState())

    fun import(uri: Uri) {
        if (importing.value) return
        viewModelScope.launch {
            importing.value = true
            message.value = when (val result = importer.import(uri)) {
                is ImportResult.Imported, is ImportResult.Rehydrated -> null
                is ImportResult.Duplicate -> NowMessage.Duplicate
                is ImportResult.Failed -> NowMessage.ImportFailed(result.reason)
                is ImportResult.Rejected -> NowMessage.PdfRejected(result.reason)
            }
            importing.value = false
        }
    }

    // Pause/resume only: starting playback needs the reader's viewport.
    fun pause(): Unit = controller.pause()

    fun resume(): Unit = controller.resume()

    fun setGoal(minutes: Int) {
        viewModelScope.launch { settings.update { it.copy(dailyGoalMinutes = minutes) } }
    }

    fun messageShown() {
        message.value = null
    }

    private data class DeskContent(val hero: HeroItem?, val desk: List<DeskItem>, val isEmpty: Boolean)

    private fun deskContent(
        library: List<LibraryBook>,
        saved: Map<BookId, ReadingPosition>,
        player: PlaybackState,
        rate: Float,
    ): DeskContent {
        val held = player.bookId?.takeIf { player.status in HELD }?.let { id -> library.firstOrNull { it.book.id == id } }
        val lastTouched = { item: LibraryBook -> saved[item.book.id]?.updatedAtMillis ?: Long.MIN_VALUE }
        val withPosition = library.filter { saved[it.book.id] != null }
        val heroBook = held
            ?: withPosition.filter { it.status == ShelfStatus.READING }.maxByOrNull(lastTouched)
            ?: withPosition.maxByOrNull(lastTouched)
        val hero = heroBook?.let { heroItem(it, saved[it.book.id], if (it === held) player.status else null, rate) }

        val others = library.filter { it.book.id != heroBook?.book?.id }
        val reading = others.filter { it.status == ShelfStatus.READING }.sortedByDescending(lastTouched)
        val unread = others.filter { it.status == ShelfStatus.UNREAD }.sortedByDescending { it.addedAtMillis }
        val desk = (reading + unread).take(DESK_SIZE).map { item ->
            val position = saved[item.book.id]
            DeskItem(item.book, BookProgress.displayPercent(progress(item.book, position), item.status), started = item.status != ShelfStatus.UNREAD || position != null)
        }
        return DeskContent(hero, desk, library.isEmpty())
    }

    private fun heroItem(item: LibraryBook, position: ReadingPosition?, status: PlaybackStatus?, rate: Float): HeroItem {
        val chapterIndex = position?.chapterIndex ?: 0
        val offset = position?.charOffset ?: 0
        val chapter = item.book.chapters.getOrNull(chapterIndex)
        val remaining = RemainingTimeEstimator.estimate(
            estimatedChars = item.estimatedChars,
            charsRead = ((chapter?.startCharInBook ?: 0) + offset).toLong(),
            chapterCharsLeft = chapter?.let { (it.charCount - offset).toLong() },
            speed = rate,
        )
        return HeroItem(item.book, chapterIndex, BookProgress.displayPercent(progress(item.book, position), item.status), remaining, status)
    }

    private fun goalState(streak: StreakSummary, minutes: Int): GoalState = GoalState(
        todayMinutes = (streak.todaySeconds / 60).toInt(),
        goalMinutes = minutes,
        goalMet = streak.todayGoalMet,
        progress = streak.goalProgress.coerceIn(0f, 1f),
        streakDays = streak.currentStreakDays,
        streakQualifiedToday = streak.todayStreakQualified,
    )

    /** (startCharInBook + charOffset) as a share of the book; 0 when either is unknown. */
    private fun progress(book: Book, position: ReadingPosition?): Int {
        val total = book.totalChars
        if (total <= 0 || position == null) return 0
        val chapter = book.chapters.getOrNull(position.chapterIndex) ?: return 0
        return ((chapter.startCharInBook + position.charOffset).toLong() * 100 / total).toInt().coerceIn(0, 100)
    }

    private companion object {
        const val DESK_SIZE = 3

        /** Statuses in which the player still holds a book (active or paused). */
        val HELD: Set<PlaybackStatus> = setOf(
            PlaybackStatus.PREPARING,
            PlaybackStatus.PLAYING,
            PlaybackStatus.BUFFERING,
            PlaybackStatus.PAUSED,
        )
    }
}
