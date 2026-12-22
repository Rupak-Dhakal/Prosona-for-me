package app.dinle.ui.reader

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.R
import app.dinle.core.model.BlockKind
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TextSegment
import app.dinle.data.PageFlipMode
import app.dinle.data.db.BookmarkKind
import app.dinle.fonts.resolveReaderFont
import app.dinle.playback.PlaybackEvent
import app.dinle.playback.ResourceGovernor
import app.dinle.ui.cast.VoiceCastScreen
import app.dinle.ui.cast.voiceCastViewModel
import app.dinle.ui.common.BookDirection
import app.dinle.ui.common.forBookText
import app.dinle.ui.common.forUiTextOnPage
import app.dinle.ui.common.isRtl
import app.dinle.ui.nav.ReaderJump
import app.dinle.ui.pronunciation.BookPronunciationSheet
import app.dinle.ui.reader.paging.PageSlice
import app.dinle.ui.reader.paging.PagerOverlayLayout
import app.dinle.ui.reader.paging.ScrollJumpBackState
import app.dinle.ui.reader.paging.ScrollPageMapper
import app.dinle.ui.reader.paging.lineAnchorOffset
import app.dinle.ui.theme.CardShape
import app.dinle.ui.theme.DinleTheme
import app.dinle.ui.theme.DurationMedium
import app.dinle.ui.theme.DurationShort
import app.dinle.ui.theme.EmphasizedEasing
import app.dinle.ui.theme.LocalAppPalette
import app.dinle.ui.theme.LocalPalette
import app.dinle.ui.theme.Palette
import app.dinle.ui.theme.TABULAR_NUMS
import app.dinle.ui.theme.bookTextStyle
import app.dinle.ui.theme.resolve
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** LazyColumn item 0 is the "previous chapter" row, so block b is item b + 1. */
private const val FIRST_BLOCK_ITEM = 1
private const val MANUAL_SAVE_IDLE_MS = 800L
private const val FOLLOW_BAND_TOP = 0.15f
private const val FOLLOW_BAND_BOTTOM = 0.75f
private const val FOLLOW_TARGET = 0.30f
private const val LAYOUT_WAIT_MS = 1_000L
private val RESTORE_TOP_GAP = 48.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    container: AppContainer,
    bookId: BookId,
    onBack: () -> Unit,
    onOpenModels: () -> Unit,
    /** v1.2: open at a saved sentence (from Bookmarks & Quotes) instead of the saved place; applied once. */
    jump: ReaderJump? = null,
) {
    val vm: ReaderViewModel = viewModel(
        key = "reader-${bookId.value}",
        factory = viewModelFactory {
            initializer {
                ReaderViewModel(
                    bookId, container.bookRepository, container.positionRepository,
                    container.chapterTextCache, container.epubImporter, container.settingsRepository,
                    container.playback, container.playbackEngine.events, container.playbackEngine.sleepTimer,
                    container.modelRepository.observeModels(), container.playbackEngine::voiceChanged,
                    container.bookmarkRepository, container.pronunciationRepository,
                    runtime = container.playbackEngine.runtimeState,
                    castRepository = container.castRepository,
                )
            }
        },
    )
    // The VM outlives this route (Activity-scoped), so the jump is a one-shot per visit, not a constructor argument.
    var jumpDone by rememberSaveable(jump) { mutableStateOf(false) }
    LaunchedEffect(jump) {
        if (jump != null && !jumpDone) {
            jumpDone = true
            vm.jumpTo(jump)
        }
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    // v1.5.2 §2.4: AUTO follows the resolved app theme (System, Paper, Night or AMOLED), not the raw system setting.
    val appPalette = LocalAppPalette.current
    // §4.6: the whole reader (bars, sheets, dialogs) takes the reader theme's palette.
    val palette = settings.readerTheme.resolve(appPalette)
    SystemBarsFor(palette, appLight = appPalette.isLight)
    // v1.4 §5: the reader window's own brightness; restored to the system's when the reader leaves.
    ReaderWindowBrightness(settings, palette)
    DinleTheme(palette) {
        ReaderContent(container, vm, onBack, onOpenModels)
    }
}

/** Status- and navigation-bar icons follow the reader's palette, and go back to the app theme's ([appLight]) on leaving. */
@Composable
private fun SystemBarsFor(palette: Palette, appLight: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(palette, appLight) {
        val bars = WindowCompat.getInsetsController(window, view)
        bars.isAppearanceLightStatusBars = palette.isLight
        bars.isAppearanceLightNavigationBars = palette.isLight
        onDispose {
            bars.isAppearanceLightStatusBars = appLight
            bars.isAppearanceLightNavigationBars = appLight
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderContent(container: AppContainer, vm: ReaderViewModel, onBack: () -> Unit, onOpenModels: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val contents by vm.contents.collectAsStateWithLifecycle()
    // v1.4.0 polish: the leading cover page's spine index, once its picture is confirmed.
    val cover by vm.cover.collectAsStateWithLifecycle()
    val ruleCount by vm.pronunciationRuleCount.collectAsStateWithLifecycle()
    // The sentence the pronunciation sheet previews (the long-pressed one), or null when opened from Listening.
    var pronunciationSample by rememberSaveable { mutableStateOf<String?>(null) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val listen by vm.listen.collectAsStateWithLifecycle()
    val runtime by vm.runtime.collectAsStateWithLifecycle()
    val voice by vm.voice.collectAsStateWithLifecycle()
    var sheet by rememberSaveable { mutableStateOf<ReaderSheet?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(vm) {
        vm.events.collect { event ->
            // v1.7.1: a calm line with no action; the safety net returns to the main voice on its own.
            if (event is PlaybackEvent.AutoEco) {
                snackbar.showSnackbar(
                    message = resources.getString(
                        if (event.cause == ResourceGovernor.Cause.RUNWAY) R.string.autoeco_runway else R.string.autoeco_hot,
                    ),
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }
    // The list registers how to read its viewport; Play asks it at press time (§3.1 resolution).
    val probe = remember { ViewportProbe() }
    val book = state.book
    val chapter = state.chapter
    // What is heard (the dock pill); before the first Play, the main voice the app always prefers.
    val engine = listen.engine ?: settings.engine
    // v1.4 §4.1: the chosen font; an id that no longer resolves (deleted custom font) reads as Literata.
    val fontRepository = container.customFontRepository
    val customFonts by fontRepository.fonts.collectAsStateWithLifecycle()
    val readerFont = remember(settings.fontId, customFonts) {
        resolveReaderFont(settings.fontId, customFonts, fontRepository::loadFamily)
    }
    // v1.4 §3.1: VERTICAL is the v1.3 list; HORIZONTAL pages. The mode is a UI preference: playback keeps running.
    val horizontal = settings.pageFlipMode == PageFlipMode.HORIZONTAL
    PageFlipModeSwitchEffect(settings.pageFlipMode, vm)
    // Listen / Sync / Read: picked once per visit from how the book is playing (rotation keeps the visit's mode).
    val mode by vm.mode.collectAsStateWithLifecycle()
    val speaker by vm.speaker.collectAsStateWithLifecycle()
    val anchor by vm.anchor.collectAsStateWithLifecycle()
    var modeEntered by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) {
        if (!modeEntered) {
            modeEntered = true
            vm.enterReader()
        }
    }
    // HORIZONTAL's middle tap and READ's tap toggle the chrome; a new mode starts with it shown.
    var chromeHidden by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(mode) { chromeHidden = false }
    val chromeVisible = readerChromeVisible(mode, horizontal, chromeHidden)
    // The audible (or last spoken) sentence's place in the displayed chapter: the dock's and the stage's bar.
    val progressRef = chapter?.let { if (listen.active) listen.current else vm.lastSpoken(it) }
    val chapterProgress = if (chapter != null && progressRef?.chapterIndex == chapter.chapterIndex && chapter.segments.isNotEmpty()) {
        (progressRef.segmentIndex + 1f) / chapter.segments.size
    } else {
        null
    }
    val onPlayPause = { if (horizontal) vm.onPlayPausePage(probe.readPage()) else vm.onPlayPause(probe.read()) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            ChromeSlot(chromeVisible, onReveal = { chromeHidden = false }) {
                ReaderTopBar(
                    book, state.chapterIndex, cover, onBack,
                    onSearch = { sheet = ReaderSheet.Search },
                    onContents = { sheet = ReaderSheet.Contents },
                    onText = { sheet = ReaderSheet.Text },
                )
            }
        },
        bottomBar = {
            if (book != null) ChromeSlot(chromeVisible, onReveal = { chromeHidden = false }) {
                Column {
                    when (mode) {
                        // The stage carries its own transport; only the mode bar stays docked.
                        ReaderMode.LISTEN -> Unit
                        ReaderMode.SYNC -> ListenBar(
                            listen = listen,
                            engine = engine,
                            speed = settings.speed,
                            chapterProgress = chapterProgress,
                            onPlayPause = onPlayPause,
                            onSkip = vm::skip,
                            onOpenListening = { sheet = ReaderSheet.Listening },
                            onOpenModels = onOpenModels,
                            downgradeReason = runtime.downgradeReason,
                            applyNavigationInsets = false,
                        )
                        ReaderMode.READ -> {
                            val anchorSegment = chapter?.segmentIndexAt(anchor)?.takeIf { it >= 0 }
                            ReaderReadControls(
                                bookRtl = book.language.isRtl,
                                fraction = bookFraction(book, state.chapterIndex, anchor),
                                bookmarked = anchorSegment?.let { vm.savedOn(it, BookmarkKind.BOOKMARK) } != null,
                                canBookmark = anchorSegment != null,
                                onToggleBookmark = { anchorSegment?.let(vm::toggleBookmark) },
                            )
                        }
                    }
                    ReaderModeBar(mode, vm::setMode)
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val error = state.error
            when {
                error != null -> ReaderErrorView(
                    error,
                    onRetry = { vm.openChapter(state.chapterIndex) },
                    onBack = onBack,
                    modifier = Modifier.align(Alignment.Center),
                )
                book == null || chapter == null -> Loading(Modifier.align(Alignment.Center))
                else -> {
                    val bookStyle = bookTextStyle(
                        settings.fontScale, settings.lineHeight, rememberReaderTextShaping(book.language),
                        MaterialTheme.colorScheme.onSurface, readerFont.family,
                    )
                    // Under the Listen stage the text stays composed (its scroll, page and layouts survive, and Play still
                    // reads its viewport) but leaves the accessibility tree.
                    Box(Modifier.fillMaxSize().then(if (mode == ReaderMode.LISTEN) Modifier.clearAndSetSemantics {} else Modifier)) {
                        // The canvas reads in the book's direction, not the app's: an Arabic book turns its pages to the
                        // left under an English UI, and an English one to the right under an Arabic UI.
                        BookDirection(book.language.isRtl) {
                            // key: a new chapter gets a fresh list (or pager) state and layout cache.
                            key(state.chapterIndex) {
                                val saved = savedOffsets(bookmarks, state.chapterIndex)
                                if (horizontal) {
                                    ReaderPager(
                                        book, state, chapter, listen, bookStyle, vm, probe, onBack, saved,
                                        onToggleChrome = { chromeHidden = !chromeHidden },
                                        chromeVisible = chromeVisible,
                                        cover = cover,
                                    )
                                } else if (cover != null && state.chapterIndex == cover) {
                                    CoverScroll(book, ReadableChapters.next(book.chapters, state.chapterIndex), vm, onBack)
                                } else {
                                    ChapterList(
                                        book, state, chapter, listen, bookStyle, vm, probe, onBack, saved, cover,
                                        // READ: a tap on the text toggles the chrome (the pager's middle tap does the same).
                                        onBodyTap = if (mode == ReaderMode.READ) ({ chromeHidden = !chromeHidden }) else null,
                                    )
                                }
                            }
                        }
                    }
                    // HORIZONTAL draws "Return to audio" itself, just above its page band (§14.3), so it never
                    // overlaps the page row; VERTICAL keeps the v1.3 pill, at the same height (v1.5.1).
                    if (!horizontal) {
                        ReturnPill(
                            visible = listen.active && !state.follow,
                            onClick = vm::returnToAudio,
                            // v1.5.1: above the page band, as in HORIZONTAL, so it never covers the page row.
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = PagerOverlayLayout.CHIPS_BOTTOM_DP.dp),
                        )
                    }
                }
            }
            if (mode == ReaderMode.LISTEN && book != null && error == null) {
                val heard = vm.heardSegment()
                ReaderListenStage(
                    book = book,
                    chapterTitle = chapter?.let { book.chapters.getOrNull(it.chapterIndex)?.title }.orEmpty(),
                    listen = listen,
                    speaker = speaker,
                    speed = settings.speed,
                    chapterProgress = chapterProgress,
                    bookmarked = heard?.let { vm.savedOn(it, BookmarkKind.BOOKMARK) } != null,
                    canActOnSentence = heard != null,
                    onPlayPause = onPlayPause,
                    onSkip = vm::skip,
                    onOpenListening = { sheet = ReaderSheet.Listening },
                    onOpenModels = onOpenModels,
                    onOpenContents = { sheet = ReaderSheet.Contents },
                    onToggleBookmark = { heard?.let(vm::toggleBookmark) },
                    onQuote = { heard?.let(vm::openSentenceActions) },
                )
            }
            // v1.4 §5: an overlay below the pinned top bar; it never moves the text (D14). Part of the chrome; not on
            // the Listen stage, which has no text to light.
            if (chromeVisible && mode != ReaderMode.LISTEN) BrightnessStrip(settings, vm::updateSettings, Modifier.align(Alignment.TopCenter))
        }
    }

    when (sheet) {
        ReaderSheet.Contents -> book?.let {
            ContentsSheet(
                it,
                state.chapterIndex,
                listen,
                bookmarks = bookmarks,
                contents = contents,
                currentOffset = vm.anchorOffset,
                // The audible sentence's start when its chapter is the one shown; else that chapter's start.
                audible = listen.current?.takeIf { listen.engaged }?.let { ref ->
                    ref.chapterIndex to (chapter?.takeIf { it.chapterIndex == ref.chapterIndex }?.segments?.getOrNull(ref.segmentIndex)?.start ?: 0)
                },
                onOpenEntry = { chapterIndex, charOffset -> sheet = null; vm.openContentsEntry(chapterIndex, charOffset) },
                onOpenBookmark = { b -> sheet = null; vm.jumpTo(ReaderJump(b.chapterIndex, b.charOffset)) },
                onDeleteBookmark = { b -> vm.deleteBookmark(b.id) },
                onDismiss = { sheet = null },
            )
        }
        ReaderSheet.Search -> book?.let {
            SearchSheet(
                vm.search,
                it,
                // Same path as a quote opened from the Journal: both modes land on the hit's sentence (§13.4).
                onOpen = { hit -> sheet = null; vm.jumpTo(ReaderJump(hit.chapterIndex, hit.charOffset)) },
                onDismiss = { sheet = null },
            )
        }
        ReaderSheet.Text -> TextThemeSheet(settings, vm, container.customFontRepository, book?.language, onDismiss = { sheet = null })
        ReaderSheet.Listening -> {
            val castVm = book?.let { voiceCastViewModel(container, it) }
            val cast = castVm?.state?.collectAsStateWithLifecycle()?.value
            ListeningSheet(
                listen,
                runtime = runtime,
                prosodyPreset = settings.prosodyPreset,
                speed = settings.speed,
                voice = voice,
                vm = vm,
                pronunciationRuleCount = ruleCount,
                onOpenPronunciation = {
                    pronunciationSample = null
                    sheet = ReaderSheet.Pronunciation
                },
                onDismiss = { sheet = null },
                cast = cast,
                onVoiceMode = { castVm?.setMode(it) },
                onOpenVoiceCast = { sheet = ReaderSheet.VoiceCast },
            )
        }
        // v1.5.0: full screen over the reader; back returns to the Listening sheet it was opened from.
        ReaderSheet.VoiceCast -> book?.let {
            VoiceCastScreen(voiceCastViewModel(container, it), onDismiss = { sheet = ReaderSheet.Listening })
        }
        ReaderSheet.Pronunciation -> book?.let {
            BookPronunciationSheet(container, it, pronunciationSample, onDismiss = { sheet = null })
        }
        null -> Unit
    }

    // v1.2: long-press actions on one sentence. Saved rows are matched by offset, like every persisted position.
    val actionSegment = state.actionSegment
    val actionText = actionSegment?.let(vm::sentenceText)
    if (actionSegment != null && actionText != null && sheet == null) {
        // Reads vm.bookmarks.value; `bookmarks` above is collected here, so a change recomposes this.
        val bookmark = vm.savedOn(actionSegment, BookmarkKind.BOOKMARK)
        val quote = vm.savedOn(actionSegment, BookmarkKind.QUOTE)
        SentenceActionSheet(
            sentenceText = actionText,
            bookmarked = bookmark != null,
            quote = quote,
            onToggleBookmark = { vm.toggleBookmark(actionSegment) },
            onSaveQuote = { note ->
                vm.saveQuote(actionSegment, note)
                vm.closeSentenceActions()
            },
            onRemoveQuote = {
                quote?.let { vm.deleteBookmark(it.id) }
                vm.closeSentenceActions()
            },
            onFixPronunciation = {
                pronunciationSample = actionText
                vm.closeSentenceActions()
                sheet = ReaderSheet.Pronunciation
            },
            onDismiss = vm::closeSentenceActions,
            onListenFromHere = { vm.listenFrom(actionSegment) },
        )
    }
}

private enum class ReaderSheet { Search, Contents, Text, Listening, Pronunciation, VoiceCast }

/**
 * v1.4 §3.1: a change of page-flip mode while a chapter is shown lands the new view on the audible sentence (while
 * listening) or the anchor. The first mode seen (screen entry, rotation) is not a switch.
 */
@Composable
private fun PageFlipModeSwitchEffect(mode: PageFlipMode, vm: ReaderViewModel) {
    var shown by remember { mutableStateOf<PageFlipMode?>(null) }
    LaunchedEffect(mode) {
        val previous = shown
        shown = mode
        if (previous != null && previous != mode) vm.onPageFlipModeChanged(mode)
    }
}

/**
 * v1.4 §3.1 chrome (top bar, ListenBar) in HORIZONTAL. The Scaffold slot keeps its size whether shown or hidden, so
 * the page area never changes and hiding never re-paginates (D14); hidden, the bar fades out, leaves the
 * accessibility tree, and a tap on its place brings the chrome back instead of reaching the invisible buttons.
 * Visible (always, in VERTICAL) it is the bar exactly as before.
 */
@Composable
private fun ChromeSlot(visible: Boolean, onReveal: () -> Unit, content: @Composable () -> Unit) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(DurationShort), label = "chrome")
    Box {
        Box(Modifier.graphicsLayer { this.alpha = alpha }.then(if (visible) Modifier else Modifier.clearAndSetSemantics {})) {
            content()
        }
        if (!visible) {
            val reveal by rememberUpdatedState(onReveal)
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { reveal() } })
        }
    }
}

/** Start offsets of the saved sentences in [chapterIndex] (bookmarks and quotes alike). */
private fun savedOffsets(bookmarks: List<app.dinle.data.db.BookmarkEntity>, chapterIndex: Int): Set<Int> =
    bookmarks.asSequence().filter { it.chapterIndex == chapterIndex }.map { it.charOffset }.toSet()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTopBar(
    book: Book?,
    chapterIndex: Int,
    cover: Int?,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onContents: () -> Unit,
    onText: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    // Pinned (D14): the viewport height must not change while a chapter is shown.
    TopAppBar(
        title = {
            Column {
                Text(book?.title.orEmpty(), style = rememberReaderTextShaping(book?.language).applyTo(MaterialTheme.typography.titleMedium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val chapterTitle = book?.chapters?.getOrNull(chapterIndex)?.title.orEmpty()
                Text(
                    when {
                        book == null -> ""
                        // v1.4.0 polish: the cover page is "Cover" / "Kapak", never a numbered chapter.
                        chapterIndex == cover -> stringResource(R.string.reader_cover)
                        chapterTitle.isBlank() -> stringResource(R.string.chapter_number, ReadableChapters.displayNumber(book.chapters, chapterIndex))
                        else -> chapterTitle
                    },
                    style = MaterialTheme.typography.labelMedium.forBookText(),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
            }
        },
        actions = {
            // v1.4 rc2 §13.4: search sits directly left of Contents.
            IconButton(onClick = onSearch, enabled = book != null) {
                Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.reader_search))
            }
            IconButton(onClick = onContents, enabled = book != null) {
                Icon(painterResource(R.drawable.ic_toc), contentDescription = stringResource(R.string.reader_contents))
            }
            IconButton(onClick = onText) {
                Icon(painterResource(R.drawable.ic_text_format), contentDescription = stringResource(R.string.reader_text_and_theme))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface, scrolledContainerColor = colors.surface),
        modifier = Modifier.drawBehind {
            val y = size.height - 0.5.dp.toPx()
            drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        },
    )
}

@Composable
private fun Loading(modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
        Text(
            stringResource(R.string.reader_opening),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun ReaderErrorView(error: ReaderError, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 360.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            painterResource(R.drawable.ic_info),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(32.dp),
        )
        Text(
            stringResource(
                when (error) {
                    ReaderError.BookMissing -> R.string.reader_error_book_missing
                    ReaderError.ChapterUnreadable -> R.string.reader_error_chapter
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
        )
        if (error == ReaderError.ChapterUnreadable) {
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
        }
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back_to_library)) }
    }
}

/** Overlays the list or pages (it never resizes the viewport); only while listening and not following. */
@Composable
internal fun ReturnPill(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(DurationMedium, easing = EmphasizedEasing)) + slideInVertically(tween(DurationMedium)) { it / 2 },
        exit = fadeOut(tween(DurationShort)),
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface,
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = if (LocalPalette.current.isLight) 3.dp else 0.dp,
            modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
            Row(
                Modifier.height(40.dp).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_graphic_eq), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.reader_return_to_audio), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Lets the bottom bar read the list's viewport on demand; set by the chapter list currently shown. */
class ViewportProbe {
    var reader: (() -> Viewport?)? = null

    /** v1.4 HORIZONTAL: the page shown now, set by the pager. */
    var pageReader: (() -> PageSlice?)? = null

    fun read(): Viewport? = reader?.invoke()

    fun readPage(): PageSlice? = pageReader?.invoke()
}

@Composable
private fun ChapterList(
    book: Book,
    state: ReaderUiState,
    chapter: ChapterText,
    listen: ListenState,
    bookStyle: TextStyle,
    vm: ReaderViewModel,
    probe: ViewportProbe,
    onBack: () -> Unit,
    savedStarts: Set<Int>,
    cover: Int?,
    /** READ: what a tap on the text does instead of selecting the sentence; null keeps the selection tap. */
    onBodyTap: (() -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    // Book-derived titles are set in Literata too: they get the same shaping as the body (N8).
    val shaping = rememberReaderTextShaping(book.language)
    // Cached per visible block (§3.1 viewport anchor); entries leave with their items.
    val layouts = remember { mutableStateMapOf<Int, TextLayoutResult>() }
    val topGapPx = with(LocalDensity.current) { RESTORE_TOP_GAP.toPx() }
    // Half a line between blocks (spec §5.3); spacing goes between items, never above a block's text.
    val blockGap = with(LocalDensity.current) { (bookStyle.lineHeight * 0.5f).toDp() }
    val selected = state.selectedSegment?.let { chapter.segments.getOrNull(it) }
    // Audible segment while active; the last spoken one (dim underline) otherwise. Only if it is in this chapter.
    val spokenRef = if (listen.active) listen.current else vm.lastSpoken(chapter)
    val spoken = spokenRef?.takeIf { it.chapterIndex == chapter.chapterIndex }?.let { chapter.segments.getOrNull(it.segmentIndex) }
    var unsavedScroll by remember { mutableStateOf(false) }

    val currentChapter by rememberUpdatedState(chapter)
    DisposableEffect(listState, probe) {
        probe.reader = { readViewport(listState, currentChapter, layouts) }
        onDispose { probe.reader = null }
    }
    RestoreEffect(state.restore, listState, layouts, topGapPx, vm)
    VerticalAnchorEffect(listState, layouts, chapter, topGapPx, vm)
    ManualSaveEffect(listState, chapter, layouts, vm, onDirty = { unsavedScroll = it }, isDirty = { unsavedScroll })
    FollowEffect(listState, layouts, chapter, spoken.takeIf { listen.active && state.follow && state.restore == null })

    // v1.5.1 §1: the Pages page map for this same area, so `x / y` is the page Pages mode would show here.
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val slices = rememberReaderPages(chapter, bookStyle, maxWidth, constraints.maxHeight)
        // The 40 dp band is always reserved under the list, as under the pager: the row showing up (page map ready,
        // two pages or more) never resizes the list or moves its text.
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
            ChapterColumn(book, state, chapter, listen, vm, onBack, listState, layouts, bookStyle, blockGap, shaping, selected, spoken, savedStarts, cover, onBodyTap)
            Spacer(Modifier.fillMaxWidth().height(BAND_HEIGHT))
        }
        // After the list: the row's 48 dp touch height overhangs the band and the drag bubble rises over the text.
        ScrollPageScrubber(state, chapter, slices, listState, layouts, topGapPx, vm, onDirty = { unsavedScroll = it })
    }
}

/**
 * The chapter as a list: the header (item 0), one item per block from [FIRST_BLOCK_ITEM], then the next-chapter card.
 * Split out of [ChapterList] unchanged, so the page row can sit beside it.
 */
@Composable
private fun ColumnScope.ChapterColumn(
    book: Book,
    state: ReaderUiState,
    chapter: ChapterText,
    listen: ListenState,
    vm: ReaderViewModel,
    onBack: () -> Unit,
    listState: LazyListState,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    bookStyle: TextStyle,
    blockGap: Dp,
    shaping: ReaderTextShaping,
    selected: TextSegment?,
    spoken: TextSegment?,
    savedStarts: Set<Int>,
    cover: Int?,
    onBodyTap: (() -> Unit)?,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(blockGap),
    ) {
        item(key = "prev") {
            ChapterHeader(book, chapter, state.chapterIndex, cover, shaping, onPrevious = vm::openChapter)
        }
        if (chapter.blocks.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.reader_empty_chapter),
                    style = MaterialTheme.typography.bodyLarge.forUiTextOnPage(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(count = chapter.blocks.size, key = { "b$it" }) { b ->
            val block = chapter.blocks[b]
            val text = remember(chapter, b) { chapter.text.substring(block.start, block.end) }
            fun local(seg: TextSegment?) = seg?.takeIf { it.blockIndex == b }?.let { (it.start - block.start) until (it.end - block.start) }
            // v1.2: saved sentences of this block, found by their start offset.
            val saved = if (savedStarts.isEmpty()) {
                emptyList()
            } else {
                remember(chapter, b, savedStarts) {
                    chapter.segments.filter { it.blockIndex == b && it.start in savedStarts }.mapNotNull(::local)
                }
            }
            val marks = if (selected?.blockIndex != b && spoken?.blockIndex != b && saved.isEmpty()) {
                BlockMarks.NONE
            } else {
                BlockMarks(
                    playing = local(spoken).takeIf { listen.active },
                    spoken = local(spoken).takeIf { !listen.active },
                    selected = local(selected),
                    saved = saved,
                )
            }
            DisposableEffect(b) { onDispose { layouts.remove(b) } }
            ReaderBlock(
                text = text,
                kind = block.kind,
                marks = marks,
                bookStyle = bookStyle,
                onLayout = { layouts[b] = it },
                onTap = { if (onBodyTap != null) onBodyTap() else vm.onTap(b, it) },
                onLongPress = { vm.onLongPress(b, it) },
            )
        }
        item(key = "next") {
            val next = ReadableChapters.next(book.chapters, state.chapterIndex)?.let { book.chapters[it] }
            if (next != null) {
                NextChapterCard(next.title, ReadableChapters.displayNumber(book.chapters, next.index), shaping, onOpen = { vm.openChapter(next.index) })
            } else {
                TheEnd(onBack)
            }
        }
    }
}

/**
 * v1.5.1 §1.2–1.3: Scroll mode's page row and its jumps. The page is read through `derivedStateOf`, so scrolling
 * recomposes the row only when the top line crosses into another page. A scrubber or "Go to page" jump is the
 * user's, like a drag: it breaks follow while listening ("Return to audio") and is saved like a settled drag. The
 * voice moving the list never touches `‹ x`; a Contents, search or bookmark jump within the chapter (a restore on
 * this same list) leaves one. Keyed on the page map, so a re-pagination and a chapter change drop it.
 */
@Composable
private fun BoxScope.ScrollPageScrubber(
    state: ReaderUiState,
    chapter: ChapterText,
    slices: List<PageSlice>?,
    listState: LazyListState,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    topGapPx: Float,
    vm: ReaderViewModel,
    /** ManualSaveEffect's flag: a jump is an unsaved user move until its save below (or the stop/leave save). */
    onDirty: (Boolean) -> Unit,
) {
    val page by remember(slices, listState, chapter) {
        derivedStateOf { slices?.let { scrollPageAt(listState, chapter, layouts, topGapPx, it) } }
    }
    var jumpBack by remember(slices) { mutableStateOf(ScrollJumpBackState()) }
    val scope = rememberCoroutineScope()
    val jobs = remember { ScrollJumpJobs() }

    // The page shown while no restore is pending: where a Contents, search or bookmark jump left from.
    val stablePage = remember(slices) { IntHolder() }
    if (state.restore == null) SideEffect { stablePage.value = page }
    val restoreFrom = remember(slices) { IntHolder() }
    LaunchedEffect(state.restore, slices) {
        if (slices == null) return@LaunchedEffect
        if (state.restore != null) {
            if (restoreFrom.value == null) restoreFrom.value = stablePage.value
            return@LaunchedEffect
        }
        val from = restoreFrom.value ?: return@LaunchedEffect
        restoreFrom.value = null
        // The restore's scroll is laid out on the next frame; read the page it landed on after it.
        withFrameNanos { }
        val to = page ?: return@LaunchedEffect
        if (to != from) jumpBack = jumpBack.afterJump(from, to)
    }

    fun jump(to: Int, record: Boolean) {
        val pages = slices ?: return
        val from = page
        if (to == from) return
        vm.onUserDrag()
        onDirty(true)
        jumpBack = if (record) jumpBack.afterJump(from, to) else jumpBack.afterReturn()
        jobs.jump?.cancel()
        jobs.jump = scope.launch {
            scrollListToPage(listState, chapter, layouts, topGapPx, pages, to)
            // Saved like a settled drag, 800 ms after it lands, unless the reader is scrolling again by then (the
            // drag's own save takes over). onViewportSettled writes nothing while listening.
            delay(MANUAL_SAVE_IDLE_MS)
            if (!listState.isScrollInProgress) {
                readViewport(listState, chapter, layouts)?.let(vm::onViewportSettled)
                onDirty(false)
            }
        }
    }

    ScrollPageBand(
        slices = slices,
        currentPage = page,
        jumpBack = jumpBack,
        onJump = { jump(it, record = true) },
        onReturnToPage = { jumpBack.backPage?.let { jump(it, record = false) } },
        modifier = Modifier.align(Alignment.BottomCenter),
    )
}

/** Plain holders read from effects; nothing recomposes on them. */
private class IntHolder(var value: Int? = null)

private class ScrollJumpJobs(var jump: Job? = null)

/**
 * v1.5.1 §1.2: the page Scroll mode shows, from the Pages page map: the page of the top line's first character at the
 * restore gap (where a restore and a jump put a page's first sentence), or the last page once the list can scroll no
 * further. Null before the list's first layout (an empty layout would otherwise read as the end).
 */
private fun scrollPageAt(
    listState: LazyListState,
    chapter: ChapterText,
    layouts: Map<Int, TextLayoutResult>,
    gapPx: Float,
    slices: List<PageSlice>,
): Int? {
    val items = listState.layoutInfo.visibleItemsInfo
    if (items.isEmpty()) return null
    if (!listState.canScrollForward) return ScrollPageMapper.pageAt(slices, null, atEnd = true)
    val item = items.firstOrNull { it.offset + it.size > gapPx } ?: return null
    val b = item.index - FIRST_BLOCK_ITEM
    val offset = when {
        b < 0 -> 0
        b >= chapter.blocks.size -> chapter.text.length
        else -> {
            val block = chapter.blocks[b]
            val into = (gapPx - item.offset).coerceAtLeast(0f)
            val layout = layouts[b]
            if (layout == null) {
                // Not measured yet: the share of the block scrolled past, so a long paragraph still maps to a page.
                ScrollPageMapper.approxOffsetInBlock(block.start, block.end, into, item.size)
            } else {
                // The raw line start, not a sentence: a page starting mid-sentence is still that page (+1 px as in
                // gapAnchor, for a scroll that leaves the line top a fraction above the gap).
                block.start + layout.getLineStart(layout.getLineForVerticalPosition(into + 1f))
            }
        }
    }
    return ScrollPageMapper.pageAt(slices, offset, atEnd = false)
}

/**
 * v1.5.1 §1.2: scrolls the list to [page]'s first sentence ([ScrollPageMapper.landingOffset]), its line at the
 * restore gap like a restore, so the page read back is [page]. A block not laid out within a moment lands by the
 * character share of its measured height instead.
 */
private suspend fun scrollListToPage(
    listState: LazyListState,
    chapter: ChapterText,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    gapPx: Float,
    slices: List<PageSlice>,
    page: Int,
) {
    val offset = ScrollPageMapper.landingOffset(chapter, slices, page) ?: return
    val target = ScrollPageMapper.targetFor(chapter, offset)
    if (target.isTop || (target.blockIndex == 0 && target.localOffset == 0)) {
        listState.scrollToItem(0)
        return
    }
    val item = target.blockIndex + FIRST_BLOCK_ITEM
    listState.scrollToItem(item)
    val layout = withTimeoutOrNull(LAYOUT_WAIT_MS) { snapshotFlow { layouts[target.blockIndex] }.filterNotNull().first() }
    val intoItem = if (layout != null) {
        layout.getLineTop(layout.getLineForOffset(target.localOffset))
    } else {
        val block = chapter.blocks[target.blockIndex]
        val size = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == item }?.size ?: 0
        ScrollPageMapper.approxPixelOffset(target.localOffset, block.end - block.start, size).toFloat()
    }
    listState.scrollBy(intoItem - gapPx)
}

/**
 * v1.4 §3.3: reports the sentence at the restore gap (48 dp below the top) as the reading anchor, so a switch to
 * pages lands where this list is. Read where a restore puts a sentence, so a round trip between the modes is stable.
 * Nothing on screen changes; the ViewModel ignores it while a restore is pending.
 */
@Composable
private fun VerticalAnchorEffect(
    listState: LazyListState,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    chapter: ChapterText,
    topGapPx: Float,
    vm: ReaderViewModel,
) {
    LaunchedEffect(listState, chapter) {
        snapshotFlow { gapAnchor(listState, chapter, layouts, topGapPx) }
            .filterNotNull()
            .collect { vm.onVerticalAnchor(chapter.chapterIndex, it) }
    }
}

/** The anchor offset of the line at [gapPx] in the list's viewport; null before the first layout. */
private fun gapAnchor(listState: LazyListState, chapter: ChapterText, layouts: Map<Int, TextLayoutResult>, gapPx: Float): Int? {
    val items = listState.layoutInfo.visibleItemsInfo
    // The first item reaching below the gap (one in the spacing above it counts from its first line).
    val item = items.firstOrNull { it.offset + it.size > gapPx } ?: return null
    val b = item.index - FIRST_BLOCK_ITEM
    return when {
        b < 0 -> 0 // the chapter header: the chapter start
        b >= chapter.blocks.size -> chapter.text.length // the next-chapter card: the chapter end
        else -> {
            val block = chapter.blocks[b]
            val layout = layouts[b] ?: return viewportAnchorOffset(chapter, b, null)
            // +1 px: a restore's scroll can leave the line top a fraction above the gap.
            val line = layout.getLineForVerticalPosition((gapPx - item.offset).coerceAtLeast(0f) + 1f)
            lineAnchorOffset(chapter, block.start + layout.getLineStart(line), block.start + layout.getLineEnd(line))
        }
    }
}

/** Item 0, the only place for the chapter header (I2): previous link, "Chapter n of m", the title and a rule. */
@Composable
private fun ChapterHeader(book: Book, chapter: ChapterText, index: Int, cover: Int?, shaping: ReaderTextShaping, onPrevious: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)) {
        // Textless spine items are stepped over; before the first real chapter only the cover page, if there is one.
        val prev = ReadableChapters.previous(book.chapters, index, cover)?.let { book.chapters[it] }
        if (prev != null) {
            TextButton(onClick = { onPrevious(prev.index) }) {
                Text(stringResource(R.string.reader_previous_chapter), style = MaterialTheme.typography.labelLarge.forUiTextOnPage(), color = colors.primary)
            }
        }
        Spacer(Modifier.height(if (prev != null) 16.dp else 32.dp))
        Text(
            // Counted over the chapters with text: a cover-first book's spine 1 is "Chapter 1 of 12".
            stringResource(R.string.chapter_of, ReadableChapters.displayNumber(book.chapters, index), ReadableChapters.displayTotal(book.chapters)),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS).forUiTextOnPage(),
            color = colors.onSurfaceVariant,
        )
        val title = book.chapters.getOrNull(index)?.title.orEmpty()
        if (title.isNotBlank() && !firstBlockRepeats(chapter, title)) {
            Text(
                title,
                style = shaping.applyTo(MaterialTheme.typography.headlineSmall),
                color = colors.onSurface,
                modifier = Modifier.padding(top = 4.dp).semantics { heading() },
            )
        }
        Box(Modifier.padding(top = 16.dp).width(48.dp).height(1.dp).drawBehind { drawRect(colors.outlineVariant) })
    }
}

/** The chapter's first block is a HEADING saying the title already: don't print it twice. */
internal fun firstBlockRepeats(chapter: ChapterText, title: String): Boolean {
    val first = chapter.blocks.firstOrNull()?.takeIf { it.kind == BlockKind.HEADING } ?: return false
    fun norm(s: String) = s.trim().replace(Regex("\\s+"), " ").lowercase()
    return norm(chapter.text.substring(first.start, first.end)) == norm(title)
}

@Composable
internal fun NextChapterCard(title: String, number: Int, shaping: ReaderTextShaping, onOpen: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 48.dp)) {
        Surface(onClick = onOpen, color = MaterialTheme.colorScheme.surfaceContainerLow, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.reader_next_chapter),
                        style = MaterialTheme.typography.labelMedium.forUiTextOnPage(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        // [number] is the displayed one (ReadableChapters.displayNumber), not the spine index.
                        title.ifBlank { stringResource(R.string.chapter_number, number) },
                        style = shaping.applyTo(MaterialTheme.typography.titleMedium),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
            }
        }
    }
}

@Composable
internal fun TheEnd(onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.reader_the_end),
            style = MaterialTheme.typography.headlineSmall.copy(fontStyle = FontStyle.Italic).forUiTextOnPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 16.dp).width(48.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(onClick = onBack) { Text(stringResource(R.string.action_back_to_library)) }
    }
}

/** §3.1 restore: the saved segment's line sits 48 dp below the top of the viewport. */
@Composable
private fun RestoreEffect(
    target: RestoreTarget?,
    listState: LazyListState,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    topGapPx: Float,
    vm: ReaderViewModel,
) {
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (target.blockIndex == 0 && target.localOffset == 0) {
            listState.scrollToItem(0)
        } else {
            listState.scrollToItem(target.blockIndex + FIRST_BLOCK_ITEM)
            val layout = snapshotFlow { layouts[target.blockIndex] }.filterNotNull().first()
            val lineTop = layout.getLineTop(layout.getLineForOffset(target.localOffset))
            listState.scrollBy(lineTop - topGapPx)
        }
        vm.restoreDone()
    }
}

/**
 * MANUAL writes only follow a user drag (programmatic restore scrolls never write, or every open would
 * drift the position), and only after 800 ms of scroll idle. A drag still unsaved at Activity stop is saved then.
 */
@Composable
private fun ManualSaveEffect(
    listState: LazyListState,
    chapter: ChapterText,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    vm: ReaderViewModel,
    onDirty: (Boolean) -> Unit,
    isDirty: () -> Boolean,
) {
    val currentChapter by rememberUpdatedState(chapter)
    fun viewport(): Viewport? = readViewport(listState, currentChapter, layouts)

    LaunchedEffect(listState) {
        launch {
            listState.interactionSource.interactions.collect {
                if (it is DragInteraction.Start) {
                    onDirty(true)
                    vm.onUserDrag()
                }
            }
        }
        snapshotFlow { listState.isScrollInProgress }.collectLatest { scrolling ->
            if (!scrolling && isDirty()) {
                delay(MANUAL_SAVE_IDLE_MS)
                viewport()?.let(vm::onViewportSettled)
                onDirty(false)
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && isDirty()) {
                viewport()?.let(vm::onViewportSettled)
                onDirty(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Leaving the reader (Back, chapter switch) within the idle window must not lose the scroll.
            if (isDirty()) viewport()?.let(vm::onViewportSettled)
        }
    }
}

/** The list's viewport in block terms, or null before the first layout. */
private fun readViewport(listState: LazyListState, chapter: ChapterText, layouts: Map<Int, TextLayoutResult>): Viewport? {
    val blocks = chapter.blocks.size
    val visible = listState.layoutInfo.visibleItemsInfo
        .filter { it.index >= FIRST_BLOCK_ITEM && it.index < FIRST_BLOCK_ITEM + blocks }
    val first = visible.firstOrNull { it.offset + it.size > 0 } ?: return null
    val firstBlock = first.index - FIRST_BLOCK_ITEM
    return Viewport(
        firstBlock = firstBlock,
        scrollOffsetInBlock = (-first.offset).coerceAtLeast(0),
        layout = layouts[firstBlock],
        visibleBlocks = (visible.first().index - FIRST_BLOCK_ITEM)..(visible.last().index - FIRST_BLOCK_ITEM),
    )
}

/**
 * §3.1 follow mode: when the audible segment's line leaves the band from 15 % to 75 % of the viewport, scroll so
 * that it sits at 30 %. Programmatic scrolls never count as user drags, so following never turns itself off.
 */
@Composable
private fun FollowEffect(
    listState: LazyListState,
    layouts: SnapshotStateMap<Int, TextLayoutResult>,
    chapter: ChapterText,
    segment: TextSegment?,
) {
    LaunchedEffect(segment) {
        val seg = segment ?: return@LaunchedEffect
        val item = seg.blockIndex + FIRST_BLOCK_ITEM
        val viewport = listState.layoutInfo.let { it.viewportEndOffset - it.viewportStartOffset }.toFloat()
        if (viewport <= 0f) return@LaunchedEffect
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == item }) listState.animateScrollToItem(item)
        val layout = withTimeoutOrNull(LAYOUT_WAIT_MS) { snapshotFlow { layouts[seg.blockIndex] }.filterNotNull().first() }
            ?: return@LaunchedEffect
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == item } ?: return@LaunchedEffect
        val localOffset = (seg.start - chapter.blocks[seg.blockIndex].start).coerceAtLeast(0)
        val lineY = info.offset + layout.getLineTop(layout.getLineForOffset(localOffset))
        if (lineY < FOLLOW_BAND_TOP * viewport || lineY > FOLLOW_BAND_BOTTOM * viewport) {
            listState.animateScrollBy(lineY - FOLLOW_TARGET * viewport)
        }
    }
}
