package app.dinle.ui.reader

import android.util.Log
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.core.model.ChapterText
import app.dinle.ui.common.UiDirection
import app.dinle.ui.common.forUiTextOnPage
import app.dinle.ui.reader.paging.ChapterPaginator
import app.dinle.ui.reader.paging.PageFragment
import app.dinle.ui.reader.paging.PageReturn
import app.dinle.ui.reader.paging.PageSlice
import app.dinle.ui.reader.paging.PagerOverlayLayout
import app.dinle.ui.reader.paging.PagerPages
import app.dinle.ui.reader.paging.TapZone
import app.dinle.ui.reader.paging.TextMeasurerBlockMeasurer
import app.dinle.ui.reader.paging.blockLocalOffset
import app.dinle.ui.reader.paging.followVoiceTarget
import app.dinle.ui.reader.paging.fragmentMarks
import app.dinle.ui.reader.paging.pageFragments
import app.dinle.ui.reader.paging.pageIndexFor
import app.dinle.ui.reader.paging.pageRowContent
import app.dinle.ui.reader.paging.pendingSplitTurn
import app.dinle.ui.reader.paging.readerPageGeometry
import app.dinle.ui.reader.paging.splitTurnArmed
import app.dinle.ui.reader.paging.tapZone
import app.dinle.ui.theme.TABULAR_NUMS
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** VERTICAL's column cap, so a page on a tablet keeps a readable measure. */
internal val PAGE_MAX_WIDTH = 640.dp
internal val PAGE_SIDE_PADDING = 24.dp

/** Air between the top bar and a page's first line. */
private val PAGE_TOP_PADDING = 16.dp

/** §14.3: the 40 dp band under the page area; it reduces the paginated height once and is never part of a page. */
internal val BAND_HEIGHT = PagerOverlayLayout.BAND_DP.dp

/** Page 1's compact chapter header ("Chapter n of m", the title, a rule); passed to the paginator as its reserve. */
private val HEADER_RESERVE = 88.dp
private const val PAGE_SAVE_IDLE_MS = 800L
private const val TAG = "ReaderPager"

/**
 * v1.4 spec §3.1: the HORIZONTAL reader. The displayed chapter is paginated off the main thread for the current
 * font, size, line height and page box, shown in a [HorizontalPager] with a sentinel page at each end (settling there
 * opens the neighbouring chapter), and landed on the ViewModel's anchor offset (§3.3) every time it is paginated.
 * One gesture detector per page: a tap turns the page (outer quarters) or toggles the chrome (middle half); a
 * long-press opens the sentence's actions and never turns a page.
 *
 * Swipe, tap zones and the page row all read `LocalLayoutDirection`, which here is the book's (`BookDirection` in
 * ReaderScreen): in a right-to-left book the next page lies to the left, whatever the UI's direction.
 */
@Composable
internal fun ReaderPager(
    book: Book,
    state: ReaderUiState,
    chapter: ChapterText,
    listen: ListenState,
    bookStyle: TextStyle,
    vm: ReaderViewModel,
    probe: ViewportProbe,
    onBack: () -> Unit,
    savedStarts: Set<Int>,
    onToggleChrome: () -> Unit,
    /** §14.3: the compact page row (scrubber, `‹ X`, tappable counter) exists only while the chrome shows. */
    chromeVisible: Boolean,
    /** v1.4.0 polish: the confirmed cover page's spine index, if the book has one. */
    cover: Int?,
) {
    // Saveable here, above the pagination: rotation re-paginates (ChapterPages leaves composition meanwhile), and an
    // open "Go to page" dialog should survive it. ReaderScreen keys this per chapter, so a chapter change closes it.
    val goToOpen = rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val pagerHeightPx = constraints.maxHeight - with(density) { BAND_HEIGHT.roundToPx() }
        val slices = rememberReaderPages(chapter, bookStyle, maxWidth, constraints.maxHeight)
        if (slices == null) {
            // Never a stale page: until this chapter is paginated for this box and style, only a spinner.
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), strokeWidth = 3.dp)
            // "Return to audio" must not vanish while a font change re-paginates.
            PagerChipsRow(
                returnVisible = listen.active && !state.follow, onReturn = vm::returnToAudio,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        } else {
            ChapterPages(
                book, state, chapter, listen, bookStyle, vm, probe, onBack, savedStarts, onToggleChrome, slices,
                pagerHeight = with(density) { pagerHeightPx.toDp() },
                chromeVisible = chromeVisible,
                goToOpen = goToOpen,
                cover = cover,
            )
        }
    }
}

/**
 * The chapter's Pages-mode page map for a reader area [areaWidth] wide and [areaHeightPx] tall: the page box, band,
 * top air and page-1 header reserve of [ReaderPager]. v1.5.1 §1.2: Scroll mode calls it for the same area, so both
 * modes count the same pages and a switch at one place keeps `x / y`. Null while computing.
 */
@Composable
internal fun rememberReaderPages(chapter: ChapterText, bookStyle: TextStyle, areaWidth: Dp, areaHeightPx: Int): List<PageSlice>? {
    val density = LocalDensity.current
    val pageWidthPx = with(density) { minOf(areaWidth, PAGE_MAX_WIDTH).roundToPx() }
    val pagerHeightPx = areaHeightPx - with(density) { BAND_HEIGHT.roundToPx() }
    val textHeightPx = pagerHeightPx - with(density) { PAGE_TOP_PADDING.roundToPx() }
    val reservePx = with(density) { HEADER_RESERVE.roundToPx() }
    return rememberPagination(chapter, bookStyle, pageWidthPx, textHeightPx, reservePx)
}

/** What one pagination was computed for; a result for another key is never shown. */
private data class PaginationKey(
    val chapter: ChapterText,
    val bookStyle: TextStyle,
    val widthPx: Int,
    val heightPx: Int,
    val reservePx: Int,
    val density: Float,
    val fontScale: Float,
    val locales: LocaleList,
    val direction: LayoutDirection,
)

private class Paginated(val key: PaginationKey, val slices: List<PageSlice>)

/**
 * Runs [ChapterPaginator] on `Dispatchers.Default` whenever the chapter, style or page box changes (font, size, line
 * height, rotation). Each pass gets its own [TextMeasurer], which is not thread-safe. Null while computing.
 */
@Composable
private fun rememberPagination(chapter: ChapterText, bookStyle: TextStyle, widthPx: Int, heightPx: Int, reservePx: Int): List<PageSlice>? {
    val density = LocalDensity.current
    val resolver = LocalFontFamilyResolver.current
    val direction = LocalLayoutDirection.current
    val locales = LocalLocaleList.current
    if (widthPx <= 0 || heightPx <= 0) return null
    // Colour never changes a line break: a theme switch must not re-paginate (or flash the spinner).
    val measuredStyle = bookStyle.copy(color = Color.Unspecified)
    val key = PaginationKey(chapter, measuredStyle, widthPx, heightPx, reservePx, density.density, density.fontScale, locales, direction)
    var result by remember { mutableStateOf<Paginated?>(null) }
    LaunchedEffect(key) {
        val slices = withContext(Dispatchers.Default) { paginate(key, resolver, density) }
        result = Paginated(key, slices)
    }
    return result?.takeIf { it.key == key }?.slices
}

private fun paginate(key: PaginationKey, resolver: FontFamily.Resolver, density: Density): List<PageSlice> {
    val geometry = readerPageGeometry(key.widthPx, key.heightPx, key.bookStyle, density, key.reservePx)
    return try {
        val measurer = TextMeasurerBlockMeasurer(TextMeasurer(resolver, key.locales, density, key.direction, 0), key.bookStyle, density)
        ChapterPaginator(measurer).paginate(key.chapter, geometry)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A measuring failure must not take the reader down: the chapter becomes one long (clipped) page.
        Log.w(TAG, "Pagination failed: ${e.message}")
        listOf(PageSlice(0, key.chapter.text.length))
    }
}

/** Plain flags read from gesture and lifecycle callbacks; not state, nothing recomposes on them. */
private class PagerFlags {
    /**
     * How many voice-driven animations (follow, the §13.1 split turn) are running, so neither is taken for the user
     * (spec §3.1). A count, not a flag: one finishing must not clear the guard while the other still runs.
     */
    var programmatic: Int = 0

    /** The user turned a page that is not saved yet (MANUAL write after 800 ms idle, or at stop). */
    var unsaved: Boolean = false
}

@Composable
private fun ChapterPages(
    book: Book,
    state: ReaderUiState,
    chapter: ChapterText,
    listen: ListenState,
    bookStyle: TextStyle,
    vm: ReaderViewModel,
    probe: ViewportProbe,
    onBack: () -> Unit,
    savedStarts: Set<Int>,
    onToggleChrome: () -> Unit,
    slices: List<PageSlice>,
    pagerHeight: Dp,
    chromeVisible: Boolean,
    goToOpen: MutableState<Boolean>,
    cover: Int?,
) {
    val chapterIndex = state.chapterIndex
    // Textless spine items are stepped over; before the first real chapter only the cover page, if there is one.
    val previous = ReadableChapters.previous(book.chapters, chapterIndex, cover)
    val isCover = cover != null && chapterIndex == cover
    val pages = PagerPages(hasPrevious = previous != null, sliceCount = slices.size)
    val next = ReadableChapters.next(book.chapters, chapterIndex)?.let { book.chapters[it] }
    // A fresh pager per pagination, created on the anchor's page: landing needs no scroll and no saved page index
    // from an older pagination can win over the anchor (the ViewModel keeps it across rotation). Keyed on the
    // previous page too: a cover confirmed late adds a page before page 1, and the pager must not slip by one.
    val pagerState = remember(slices, pages.hasPrevious) {
        PagerState(currentPage = pages.pagerPageOf(slices.pageIndexFor(vm.anchorOffset))) { pages.pageCount }
    }
    val flags = remember(pagerState) { PagerFlags() }
    val scope = rememberCoroutineScope()

    val selected = state.selectedSegment?.let { chapter.segments.getOrNull(it) }
    val spokenRef = if (listen.active) listen.current else vm.lastSpoken(chapter)
    val spoken = spokenRef?.takeIf { it.chapterIndex == chapter.chapterIndex }?.let { chapter.segments.getOrNull(it.segmentIndex) }

    val currentSlices by rememberUpdatedState(slices)
    DisposableEffect(pagerState, probe) {
        probe.pageReader = { pages.sliceIndexOf(pagerState.currentPage)?.let { currentSlices.getOrNull(it) } }
        onDispose { probe.pageReader = null }
    }

    // §14.2 the quiet way back: the page the last explicit jump left. No timer. Keyed on the slices, so a
    // re-pagination (new page numbers) and a chapter change (new slices) drop it.
    var pageReturn by remember(slices) { mutableStateOf<PageReturn?>(null) }

    // A restore (jump, chapter load, Contents pick) lands on the anchor the load set, then is done. v1.5.1 §1.1: a
    // Contents, search or bookmark jump within this chapter leaves the same `‹ X` way back as the scrubber. A chapter
    // load or a re-pagination creates its pager on the anchor's page, so it lands where it is and records nothing.
    LaunchedEffect(state.restore, pagerState) {
        if (state.restore == null) return@LaunchedEffect
        val from = pages.sliceIndexOf(pagerState.currentPage)
        val to = slices.pageIndexFor(vm.anchorOffset)
        pagerState.scrollToPage(pages.pagerPageOf(to))
        if (from != null && from != to) pageReturn = PageReturn.after(from, to)
        vm.restoreDone()
    }

    // A voice-driven page turn: animated, and guarded so the drag listener never sees it as the user.
    suspend fun voiceTurn(slice: Int) {
        flags.programmatic++
        try {
            pagerState.animateScrollToPage(pages.pagerPageOf(slice))
        } finally {
            flags.programmatic--
        }
    }

    val readerSettings = vm.settings.collectAsStateWithLifecycle().value
    val speed = readerSettings.speed
    val prosodyPreset = readerSettings.prosodyPreset
    val audible = listen.current?.takeIf { it.chapterIndex == chapterIndex }

    // §3.1 TTS follow: show the audible sentence's page. Never keyed on a page settle or an anchor update. When it
    // re-runs mid-sentence (resume, Return to audio, a fresh pager after re-pagination), the §13.1 estimate keeps a
    // page the split turn already reached instead of pulling back. Status, speed and the rhythm preset are keys too:
    // a speed or preset change restarts the sentence (BUFFERING, clock reset; a preset also changes the planned
    // tempo), so the reader goes back to the page where it starts and the split turn is scheduled again.
    // A3.1: PLAYING -> BUFFERING or PREPARING on the same sentence always resets the clock (a restart in place looks
    // the same), so an underrun also goes back to the sentence's first page until the next sentence is heard.
    val followStart = spoken?.start?.takeIf { listen.active && state.follow && state.restore == null }
    LaunchedEffect(followStart, listen.status, speed, prosodyPreset, pagerState) {
        val current = pages.sliceIndexOf(pagerState.currentPage) ?: -1
        val turns = if (followStart != null) vm.splitTurns(slices, spoken.start, spoken.end, speed) else emptyList()
        val elapsed = audible?.let(vm::sentenceElapsedMs) ?: 0L
        val target = followVoiceTarget(slices, followStart, turns, elapsed, current) ?: return@LaunchedEffect
        voiceTurn(target)
    }

    // §13.1: a sentence split across pages turns the page when the voice is estimated to cross the boundary. Every
    // key that changes the estimate or the permission re-keys (cancels) the wait: a new sentence, pause or
    // buffering, a speed or rhythm preset change, re-pagination, a settled page (the turn itself, or the user's),
    // follow turning off (a user swipe, tap turn, scrubber or dialog jump) and a pending restore.
    val settledSlice = pages.sliceIndexOf(pagerState.settledPage)
    LaunchedEffect(
        audible, listen.status, speed, prosodyPreset, slices, settledSlice, state.follow, state.restore, pagerState,
    ) {
        if (!splitTurnArmed(listen.status, state.follow, state.restore != null, audible, chapterIndex)) return@LaunchedEffect
        val seg = audible?.let { chapter.segments.getOrNull(it.segmentIndex) } ?: return@LaunchedEffect
        val current = settledSlice ?: return@LaunchedEffect
        val turns = vm.splitTurns(slices, seg.start, seg.end, speed)
        val next = pendingSplitTurn(turns, current, vm.sentenceElapsedMs(audible)) ?: return@LaunchedEffect
        delay(next.delayMs)
        voiceTurn(next.pageIndex)
    }

    // A user swipe turns follow off while listening (the Return to audio chip appears) and marks the page unsaved.
    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start && flags.programmatic == 0) {
                flags.unsaved = true
                vm.onUserDrag()
            }
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collectLatest { page ->
            when {
                pages.isPreviousSentinel(page) -> {
                    flags.unsaved = false
                    if (previous != null) vm.openChapterAtEnd(previous)
                }
                pages.isNextSentinel(page) -> {
                    flags.unsaved = false
                    if (next != null) vm.openChapter(next.index)
                }
                else -> {
                    val slice = pages.sliceIndexOf(page) ?: return@collectLatest
                    vm.onPageShown(chapterIndex, slices, slice)
                    if (flags.unsaved) {
                        delay(PAGE_SAVE_IDLE_MS)
                        vm.onPageSettled(chapterIndex, slices[slice])
                        flags.unsaved = false
                    }
                }
            }
        }
    }

    PageSaveOnStop(pagerState, pages, slices, flags, vm, chapterIndex)

    fun turn(delta: Int) {
        val from = if (pagerState.isScrollInProgress) pagerState.targetPage else pagerState.currentPage
        val target = (from + delta).coerceIn(0, pages.pageCount - 1)
        if (target == from) return
        // A tap-zone turn is the user's, like a swipe.
        flags.unsaved = true
        vm.onUserDrag()
        scope.launch { pagerState.animateScrollToPage(target) }
    }

    // A scrubber, dialog or way-back jump is the user's: like a swipe it breaks follow while listening and is saved
    // after 800 ms idle (the settled-page collector). It goes straight to the page: animating through 80 pages helps
    // nobody.
    fun userJump(slice: Int, record: Boolean) {
        val from = pages.sliceIndexOf(pagerState.currentPage)
        if (slice == from) return
        flags.unsaved = true
        vm.onUserDrag()
        // A new jump replaces the way back, a jump of fewer than 2 pages clears it, and the way back clears itself.
        pageReturn = if (record && from != null) PageReturn.after(from, slice) else null
        scope.launch { pagerState.scrollToPage(pages.pagerPageOf(slice)) }
    }

    /**
     * §14.2: go back to the page the last scrubber or "Go to page" jump left ([pageReturn]'s `fromPage`), as a user
     * jump that records nothing, so the way back is cleared. Called by the compact row's `‹ X` link, shown while
     * [pageReturn] is set.
     */
    fun returnToPage() {
        val back = pageReturn ?: return
        pageReturn = null
        userJump(back.fromPage, record = false)
    }

    val currentSlice = pages.sliceIndexOf(pagerState.currentPage)

    Box(Modifier.fillMaxSize()) {
        PagerColumn(pagerState, pagerHeight) { page ->
            PageGestures(onTurn = ::turn, onToggleChrome = onToggleChrome) { hitTester ->
                val slice = pages.sliceIndexOf(page)
                when {
                    slice != null && isCover -> CoverPageContent(vm)
                    slice != null -> PageText(
                        book, chapter, chapterIndex, slices[slice], isFirst = slice == 0,
                        marks = { f -> fragmentMarks(chapter, f, spoken, listen.active, selected, savedStarts) },
                        bookStyle = bookStyle,
                        vm = vm,
                        hitTester = hitTester,
                    )
                    pages.isPreviousSentinel(page) && previous != null -> PreviousChapterSentinel(book, previous, isCover = previous == cover)
                    else -> NextChapterSentinel(book, next?.index, onBack, onOpen = { next?.let { vm.openChapter(it.index) } })
                }
            }
        }
        PagerChipsRow(
            returnVisible = listen.active && !state.follow,
            onReturn = vm::returnToAudio,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // §14.3 the compact page row, an overlay over the band: it never resizes the pager, so a chrome toggle never
        // re-paginates (D14). Hidden chrome composes only the passive counter: the row takes no touches and has no
        // TalkBack node (§14.6 case 5). Drawn after the chips so the drag bubble stays on top.
        // The cover page keeps the band clean: one picture, no page numbers (its name is in the top bar).
        if (currentSlice != null && !isCover) {
            CompactPageRow(
                content = pageRowContent(chromeVisible, currentSlice, slices.size, pageReturn),
                currentSlice = currentSlice,
                maxWidth = PAGE_MAX_WIDTH,
                onJump = { userJump(it, record = true) },
                onReturnToPage = ::returnToPage,
                onOpenGoTo = { goToOpen.value = true },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (goToOpen.value && currentSlice != null && !isCover) {
        UiDirection {
            GoToPageDialog(
                currentPage = currentSlice,
                pageCount = slices.size,
                onGo = { page ->
                    goToOpen.value = false
                    userJump(page, record = true)
                },
                onDismiss = { goToOpen.value = false },
            )
        }
    }
}

/**
 * The pager over the 40 dp band; the band is the only part of the page area that is not a page. It is empty here: the
 * compact row (or, with the chrome hidden, the passive counter) is drawn over it, so its height never depends on the
 * chrome.
 */
@Composable
private fun PagerColumn(pagerState: PagerState, pagerHeight: Dp, page: @Composable (Int) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().height(pagerHeight),
        ) { page(it) }
        Spacer(Modifier.fillMaxWidth().height(BAND_HEIGHT))
    }
}

/**
 * §14.3: "Return to audio", centred 8 dp above the band (48 dp from the page area's bottom) in both chrome states, so
 * a chrome toggle never moves it. The floating "Back to page X" chip is gone (§14.2).
 */
@Composable
private fun PagerChipsRow(returnVisible: Boolean, onReturn: () -> Unit, modifier: Modifier = Modifier) {
    UiDirection {
        ReturnPill(
            visible = returnVisible,
            onClick = onReturn,
            modifier = modifier.padding(bottom = PagerOverlayLayout.CHIPS_BOTTOM_DP.dp),
        )
    }
}

/** Like VERTICAL's ManualSaveEffect: a page turned but not yet saved is saved at Activity stop or when leaving. */
@Composable
private fun PageSaveOnStop(pagerState: PagerState, pages: PagerPages, slices: List<PageSlice>, flags: PagerFlags, vm: ReaderViewModel, chapterIndex: Int) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, pagerState) {
        fun flush() {
            if (!flags.unsaved) return
            flags.unsaved = false
            pages.sliceIndexOf(pagerState.settledPage)?.let { vm.onPageSettled(chapterIndex, slices[it]) }
        }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) flush() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            flush()
        }
    }
}

/**
 * The fragments drawn on one page, registered by their Text's layout and position, so a long-press at a page point
 * finds the fragment under it and the offset inside it.
 */
private class FragmentHitTester {
    private val entries = HashMap<Int, Pair<PageFragment, TextLayoutResult>>()
    private val coordinates = HashMap<Int, LayoutCoordinates>()
    var page: LayoutCoordinates? = null

    /** Set by the page's text (sentinel pages have none): fragment and fragment-local offset of a long-press. */
    var onLongPress: ((PageFragment, Int) -> Unit)? = null

    fun layout(index: Int, fragment: PageFragment, layout: TextLayoutResult) {
        entries[index] = fragment to layout
    }

    fun position(index: Int, coords: LayoutCoordinates) {
        coordinates[index] = coords
    }

    fun clear() {
        entries.clear()
        coordinates.clear()
    }

    /** The fragment under [point] (page coordinates) and the fragment-local offset there; null between blocks. */
    fun hit(point: Offset): Pair<PageFragment, Int>? {
        val root = page?.takeIf { it.isAttached } ?: return null
        for ((index, entry) in entries) {
            val coords = coordinates[index]?.takeIf { it.isAttached } ?: continue
            val local = point - root.localPositionOf(coords, Offset.Zero)
            if (local.x < 0f || local.y < 0f || local.x > coords.size.width || local.y > coords.size.height) continue
            return entry.first to entry.second.getOffsetForPosition(local)
        }
        return null
    }
}

/**
 * The page's single gesture detector (spec §3.1): a press is either a tap (zone: previous page, chrome, next page)
 * or a long-press (the sentence's actions), never both, and never a sentence tap. TalkBack gets the same three tap
 * actions as custom actions.
 */
@Composable
private fun PageGestures(
    onTurn: (Int) -> Unit,
    onToggleChrome: () -> Unit,
    content: @Composable (FragmentHitTester) -> Unit,
) {
    val hitTester = remember { FragmentHitTester() }
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val turn by rememberUpdatedState(onTurn)
    val toggle by rememberUpdatedState(onToggleChrome)
    val previousLabel = stringResource(R.string.cd_page_previous)
    val nextLabel = stringResource(R.string.cd_page_next)
    val toggleLabel = stringResource(R.string.cd_toggle_reader_controls)
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { hitTester.page = it }
            .pointerInput(hitTester, rtl) {
                detectTapGestures(
                    onTap = { pos ->
                        when (tapZone(pos.x, size.width.toFloat(), rtl)) {
                            TapZone.PREVIOUS_PAGE -> turn(-1)
                            TapZone.NEXT_PAGE -> turn(1)
                            TapZone.TOGGLE_CHROME -> toggle()
                        }
                    },
                    onLongPress = { pos ->
                        hitTester.hit(pos)?.let { (fragment, offset) ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            hitTester.onLongPress?.invoke(fragment, offset)
                        }
                    },
                )
            }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(previousLabel) { turn(-1); true },
                    CustomAccessibilityAction(nextLabel) { turn(1); true },
                    CustomAccessibilityAction(toggleLabel) { toggle(); true },
                )
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        content(hitTester)
    }
}

/** One chapter page: on page 1 the compact header, then the page's block fragments half a line apart. */
@Composable
private fun PageText(
    book: Book,
    chapter: ChapterText,
    chapterIndex: Int,
    slice: PageSlice,
    isFirst: Boolean,
    marks: (PageFragment) -> BlockMarks,
    bookStyle: TextStyle,
    vm: ReaderViewModel,
    hitTester: FragmentHitTester,
) {
    val fragments = remember(chapter, slice) { pageFragments(chapter, slice) }
    val blockGap = with(LocalDensity.current) { (bookStyle.lineHeight * 0.5f).toDp() }
    val shaping = rememberReaderTextShaping(book.language)
    DisposableEffect(fragments) { onDispose { hitTester.clear() } }
    hitTester.onLongPress = { f, offset -> vm.onLongPress(f.blockIndex, blockLocalOffset(chapter, f, offset)) }
    Column(
        Modifier
            .widthIn(max = PAGE_MAX_WIDTH)
            .fillMaxSize()
            .padding(start = PAGE_SIDE_PADDING, end = PAGE_SIDE_PADDING, top = PAGE_TOP_PADDING),
    ) {
        if (isFirst) CompactChapterHeader(book, chapter, chapterIndex, shaping)
        if (chapter.blocks.isEmpty()) {
            Text(
                stringResource(R.string.reader_empty_chapter),
                style = MaterialTheme.typography.bodyLarge.forUiTextOnPage(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // The paginator measured exactly this stack: no gap above the first fragment, spacedBy between fragments.
        Column(verticalArrangement = Arrangement.spacedBy(blockGap)) {
            fragments.forEachIndexed { i, f ->
                val block = chapter.blocks[f.blockIndex]
                val text = remember(chapter, f) { chapter.text.substring(f.start, f.end) }
                ReaderBlock(
                    text = text,
                    kind = block.kind,
                    marks = marks(f),
                    bookStyle = bookStyle,
                    onLayout = { hitTester.layout(i, f, it) },
                    onTap = {},
                    // TalkBack's custom action (local 0) and nothing else: touches go to the page's detector.
                    onLongPress = { vm.onLongPress(f.blockIndex, blockLocalOffset(chapter, f, it)) },
                    gesturesEnabled = false,
                    showBullet = f.isBlockStart,
                    onTextPositioned = { hitTester.position(i, it) },
                )
            }
        }
    }
}

/** Page 1's header in [HEADER_RESERVE]: VERTICAL's ChapterHeader, compacted (its links are the sentinel pages). */
@Composable
private fun CompactChapterHeader(book: Book, chapter: ChapterText, index: Int, shaping: ReaderTextShaping) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().height(HEADER_RESERVE).clipToBounds()) {
        Spacer(Modifier.height(8.dp))
        Text(
            // Counted over the chapters with text: a cover-first book's spine 1 is "Chapter 1 of 12".
            stringResource(
                R.string.chapter_of,
                ReadableChapters.displayNumber(book.chapters, index),
                ReadableChapters.displayTotal(book.chapters),
            ),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS).forUiTextOnPage(),
            color = colors.onSurfaceVariant,
        )
        val title = book.chapters.getOrNull(index)?.title.orEmpty()
        if (title.isNotBlank() && !firstBlockRepeats(chapter, title)) {
            Text(
                title,
                style = shaping.applyTo(MaterialTheme.typography.titleLarge),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() },
            )
        }
        Box(Modifier.padding(top = 12.dp).width(48.dp).height(1.dp).drawBehind { drawRect(colors.outlineVariant) })
    }
}

/** The page before page 1: settling here opens the previous chapter at its last page, or the [isCover] page. */
@Composable
private fun PreviousChapterSentinel(book: Book, index: Int, isCover: Boolean) {
    val shaping = rememberReaderTextShaping(book.language)
    Column(
        Modifier.fillMaxSize().padding(horizontal = PAGE_SIDE_PADDING),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.reader_chapter_previous_swipe),
            style = MaterialTheme.typography.labelMedium.forUiTextOnPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            when {
                isCover -> stringResource(R.string.reader_cover)
                else -> book.chapters.getOrNull(index)?.title?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.chapter_number, ReadableChapters.displayNumber(book.chapters, index))
            },
            style = shaping.applyTo(MaterialTheme.typography.titleMedium),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** The page after the last one: the next chapter (opened on settling, or by its card) or "The end". */
@Composable
private fun NextChapterSentinel(book: Book, nextIndex: Int?, onBack: () -> Unit, onOpen: () -> Unit) {
    val shaping = rememberReaderTextShaping(book.language)
    Box(Modifier.fillMaxSize().widthIn(max = PAGE_MAX_WIDTH).padding(horizontal = PAGE_SIDE_PADDING), contentAlignment = Alignment.Center) {
        val next = nextIndex?.let { book.chapters.getOrNull(it) }
        if (next != null) NextChapterCard(next.title, ReadableChapters.displayNumber(book.chapters, next.index), shaping, onOpen) else TheEnd(onBack)
    }
}
