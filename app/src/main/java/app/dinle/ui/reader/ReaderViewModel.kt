package app.dinle.ui.reader

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.EpubArchive
import app.dinle.core.epub.TocNavigation
import app.dinle.core.epub.TocNode
import app.dinle.core.format.BookFormat
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.PositionSource
import app.dinle.core.model.ReadingPosition
import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.prosody.SegmentContext
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackController
import app.dinle.core.tts.PlaybackState
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.core.cast.VoiceCastMode
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.InstalledModel
import app.dinle.data.PageFlipMode
import app.dinle.data.PositionRepository
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import app.dinle.data.cast.CastRepository
import app.dinle.data.cast.SentenceSpeaker
import app.dinle.data.SettingsRepository
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.repository.BookmarkRepository
import app.dinle.data.repository.PronunciationRepository
import app.dinle.data.repository.SentenceTarget
import app.dinle.importer.EpubImporter
import app.dinle.playback.EffectivePlaybackState
import app.dinle.playback.PlaybackEngine
import app.dinle.playback.PlaybackEvent
import app.dinle.playback.ProfileResolver
import app.dinle.ui.nav.ReaderJump
import app.dinle.ui.reader.paging.CompletedSentence
import app.dinle.ui.reader.paging.PageSlice
import app.dinle.ui.reader.paging.PageTurn
import app.dinle.ui.reader.paging.SentenceClock
import app.dinle.ui.reader.paging.SplitSentenceTurnScheduler
import app.dinle.ui.reader.paging.anchorAfterSettle
import app.dinle.ui.reader.paging.firstSentenceStartOn
import app.dinle.ui.reader.paging.modeSwitchAnchor
import app.dinle.ui.reader.paging.pageBlocks
import app.dinle.ui.reader.paging.segmentAtBlockOffset
import app.dinle.ui.reader.paging.segmentOnPage
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class ReaderUiState(
    val book: Book? = null,
    val chapterIndex: Int = 0,
    val chapter: ChapterText? = null,
    val selectedSegment: Int? = null,   // the tap anchor (§3.1 play-button rule 1)
    val restore: RestoreTarget? = null, // one-shot scroll request, cleared by restoreDone()
    val follow: Boolean = true,         // §3.1 follow mode; a drag during playback turns it off
    val error: ReaderError? = null,
    val actionSegment: Int? = null,     // v1.2: the long-pressed sentence whose action sheet is open
)

/** The speaker choice for the book's language on the active engine: [current] of Voice 0..[count]-1. */
data class VoiceChoice(val kind: EngineKind, val language: BookLanguage, val count: Int, val current: Int)

/** What the screen reports about the list (when scrolling settles, and when Play is pressed). */
data class Viewport(val firstBlock: Int, val scrollOffsetInBlock: Int, val layout: TextLayoutResult?, val visibleBlocks: IntRange)

/** This book's slice of the playback state; null fields when the controller is busy with another book (or idle). */
data class ListenState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val current: SegmentRef? = null,
    val engine: EngineKind? = null,
    val error: String? = null,
    val degraded: Boolean = false,
    val sleepAtMillis: Long? = null,
    val sleepTimer: SleepTimer? = null,
) {
    val active: Boolean get() = status in PlaybackEngine.ACTIVE
    val engaged: Boolean get() = active || status == PlaybackStatus.PAUSED
}

class ReaderViewModel(
    private val bookId: BookId,
    private val books: BookRepository,
    private val positions: PositionRepository,
    private val cache: ChapterTextCache,
    private val importer: EpubImporter,
    private val settingsRepository: SettingsRepository,
    private val controller: PlaybackController,
    /** Auto-Eco notices (PlaybackEngine.events), shown as a snackbar. */
    val events: Flow<PlaybackEvent>,
    private val sleepTimer: StateFlow<SleepTimer?>,
    models: Flow<List<InstalledModel>>,
    /** PlaybackEngine.voiceChanged: re-reads the voice and restarts the current sentence with it. */
    private val onVoiceChanged: () -> Unit,
    /** v1.2: bookmarks and quotes; pronunciation rules (only counted here, applied by the playback seam). */
    private val bookmarkRepository: BookmarkRepository,
    pronunciation: PronunciationRepository,
    /**
     * A4: PlaybackEngine.runtimeState, what really plays (Auto-Eco, a lowered Standard). Shown beside the preference in
     * [settings], never written back to it.
     */
    val runtime: StateFlow<EffectivePlaybackState> = MutableStateFlow(EffectivePlaybackState()),
    /** The voice cast store, read only, for the Listen stage's speaker pill; null shows the Sona voice alone. */
    private val castRepository: CastRepository? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    val settings: StateFlow<Settings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Settings())

    val listen: StateFlow<ListenState> = combine(controller.state, sleepTimer, ::listenState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, listenState(controller.state.value, sleepTimer.value))

    /** The voice chip/sheet: shown only when the model for the active engine and this book's language has several. */
    val voice: StateFlow<VoiceChoice?> = combine(_state, settings, models, listen) { st, s, installed, l ->
        val language = st.book?.language ?: return@combine null
        val kind = l.engine ?: s.engine
        val count = ProfileResolver.model(kind, language, s, installed)?.voiceCount ?: 0
        if (count > 1) VoiceChoice(kind, language, count, s.voiceFor(kind, language).coerceIn(0, count - 1)) else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * The book's cast as the Listen stage's speaker pill reads it: who speaks in each sentence, re-read whenever the
     * cast changes (an analysis, a voice pick). Never handed to playback, which keeps its own CastPlanner.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val castView: Flow<CastView> = castRepository?.let { repo ->
        repo.observe(bookId).mapLatest { cast ->
            if (cast == null) {
                CastView.EMPTY
            } else {
                CastView(
                    bookMode = cast.mode,
                    narratorVoice = cast.narrator?.voiceId,
                    characters = cast.characters.associate { it.id to SpeakerCharacter(it.name, it.voiceId) },
                    spans = repo.sentenceSpeakers(bookId),
                )
            }
        }
    } ?: flowOf(CastView.EMPTY)

    /**
     * The Listen stage's pill: the Persona character (or narrator) of the sentence heard, or the Sona voice. While
     * heard it follows what really plays (runtime), so a step down to one voice reads as Sona, never as a choice.
     */
    val speaker: StateFlow<ActiveSpeaker> = combine(listen, runtime, voice, settings, castView) { l, rt, v, s, c ->
        val sona = ActiveSpeaker.Sona(l.engine ?: s.engine, v?.current)
        val persona = personaHeard(l.engaged, rt.effectiveNarrationMode, c.bookMode, s.defaultVoiceCastMode, c.characters.isNotEmpty())
        activeSpeaker(persona, l.current, c.spans, c.characters, c.narratorVoice, sona)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActiveSpeaker.Sona(EngineKind.QUALITY, null))

    /** Listen / Sync / Read. UI state only: a switch never reloads an engine or moves a saved position. */
    private val _mode = MutableStateFlow(ReaderMode.READ)
    val mode: StateFlow<ReaderMode> = _mode.asStateFlow()

    /** Whether a mode was already used for this book in this process (the ViewModel is Activity-scoped per book). */
    private var modeChosen = false

    /** v1.2: this book's bookmarks and quotes, in reading order (Contents › Bookmarks and the margin marks). */
    val bookmarks: StateFlow<List<BookmarkEntity>> = bookmarkRepository.observeForBook(bookId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** v1.2: enabled pronunciation rules that apply to this book (its own and its language's global ones). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val pronunciationRuleCount: StateFlow<Int> = _state.map { it.book?.language }.distinctUntilChanged()
        .flatMapLatest { language ->
            if (language == null) emptyFlow() else pronunciation.observeForBook(bookId, language).map { rules -> rules.count { it.enabled } }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    /** v1.4 rc2 §13.4: in-book search; chapter texts come from the cache without entering its LRU. */
    val search: BookSearch = BookSearch(viewModelScope, { _state.value.book }, { book, index -> cache.read(book, index) })

    /**
     * v1.4 rc3 §14.1: the Contents tree: the EPUB's own table of contents, else the flat spine list without textless
     * covers. Null while it loads; the sheet then shows the flat fallback. Read-only: positions stay spine offsets.
     */
    private val _contents = MutableStateFlow<List<TocNode>?>(null)
    val contents: StateFlow<List<TocNode>?> = _contents.asStateFlow()

    /**
     * v1.4.0 polish: the spine index of the book's cover page, once spine 0 is known to be a textless item before the
     * first text whose picture decodes; null otherwise. Shown only by stepping back from the first real chapter.
     */
    private val _cover = MutableStateFlow<Int?>(null)
    val cover: StateFlow<Int?> = _cover.asStateFlow()

    /** Reads the cover picture's bytes (EPUB image, else the extracted thumbnail); set with [cover]. */
    @Volatile private var coverSource: (() -> ByteArray?)? = null
    private var coverDecode: Deferred<ImageBitmap?>? = null

    /** A jump asked for before the book finished loading (the reader opened from a saved quote). */
    private var pendingJump: ReaderJump? = null

    /** Last persisted position: a saved TTS one is "last spoken" when nothing has played in this session. */
    private var saved: ReadingPosition? = null

    /** Chapter being loaded by auto-advance, so one audible event does not start several loads. */
    private var advancing: Int? = null

    /** Where an unreadable chapter was being opened, so "Try again" returns to that offset. */
    private var failedOffset: Int = 0

    /** [anchorOffset] as state, for the Read controls (progress, the bookmark on the anchor sentence). */
    private val _anchor = MutableStateFlow(0)
    val anchor: StateFlow<Int> = _anchor.asStateFlow()

    /**
     * v1.4 §3.3: the reading place in the displayed chapter, a chapter offset. Set by every load (the restore
     * offset), then by the view: the first sentence of a page the user or the voice turned to (HORIZONTAL), the line
     * at the restore gap (VERTICAL). Re-pagination and mode switches land on it. UI state only, never persisted; this
     * Activity-scoped ViewModel already outlives rotation, so it needs no saved-state copy.
     */
    var anchorOffset: Int = 0
        private set(value) {
            field = value
            _anchor.value = value
        }

    /**
     * v1.4 rc2 §13.1: the audible time spent in the current sentence and the calibrated reading rate. One of each per
     * reader, so the calibration survives chapter changes and page-flip mode switches. Touched on the main thread
     * only (the listen collector below and the pager's effects).
     */
    private val sentenceClock = SentenceClock()
    private val turnScheduler = SplitSentenceTurnScheduler()

    /** The sentence [sentenceClock] last saw, so a pager that runs ahead of the collector never reads a stale time. */
    private var clockRef: SegmentRef? = null

    init {
        // §13.1: feed the clock every state (and speed), from the start, independent of the book load below.
        viewModelScope.launch {
            val tempo = settingsRepository.settings.map { Triple(it.speed, it.prosodyPreset, it.pauseScale) }.distinctUntilChanged()
            combine(listen, tempo, ::Pair).collect { (l, t) ->
                clockRef = l.current
                // Spec v3: the clock keeps each sentence's own prosody, so calibrate() never plans with newer settings.
                val (speed, preset, pauseScale) = t
                sentenceClock.onState(l.status, l.current, speed, preset, pauseScale, SystemClock.elapsedRealtime())
                    ?.let(::calibrate)
            }
        }
        viewModelScope.launch {
            val stored = books.book(bookId)?.takeIf { opensInReader(books.isEpubMissing(bookId)) }
            if (stored == null) {
                _state.update { it.copy(error = ReaderError.BookMissing) }
                return@launch
            }
            val book = importer.reindexIfStale(stored)
            // §14.1: parsed once per book off the main thread; a broken TOC yields the flat fallback, never a crash.
            val tree = async {
                val toc = withContext(Dispatchers.IO) {
                    // v1.6: a PDF's chapters already are its outline; only an EPUB has a contents tree to parse.
                    runCatching { epubFile()?.let { BookIndexer.toc(it, book.chapters, book.language) } }.getOrNull()
                }
                TocNavigation.contentsTree(book.chapters, toc.orEmpty())
            }
            launch { _contents.value = tree.await() }
            val coverCheck = async { runCatching { detectCover(book) }.getOrNull() }
            // Settings › "Follow audio" is the default each time a book opens; a drag still turns it off.
            val followDefault = settingsRepository.settings.first().followAudio
            _state.update { it.copy(follow = followDefault) }
            saved = positions.observe(bookId).first()
            // Known before the first chapter shows, so page 1 of the first chapter already has its way back to the
            // cover; a slow check finishes later (the pager is keyed on it, so it never slips a page).
            _cover.value = withTimeoutOrNull(FIRST_OPEN_TOC_WAIT_MS) { coverCheck.await() }
            launch { _cover.value = coverCheck.await() }
            // While this book plays, the reader opens where the voice is, not where the last debounced write was.
            val playing = listen.value.current?.takeIf { listen.value.engaged }
            val jump = pendingJump?.takeIf { it.chapterIndex in book.chapters.indices }
            pendingJump = null
            if (jump != null) {
                _state.update { it.copy(book = book) }
                jumpTo(jump)
            } else if (playing != null && playing.chapterIndex in book.chapters.indices) {
                loadAt(book, playing)
            } else {
                val position = saved?.takeIf { it.chapterIndex in book.chapters.indices }
                if (position != null) {
                    // A position on a textless spine item (an older version opened the blank cover) lands on text.
                    val (chapterIndex, charOffset) = ReadableChapters.landing(book.chapters, position.chapterIndex, position.charOffset)
                    load(book, chapterIndex, charOffset)
                } else {
                    // §14.1 first open: skip a textless cover to the first real text. Nothing is written, and a saved
                    // position (above) always wins. The tree gets 500 ms; after that the flat rule decides.
                    val opening = withTimeoutOrNull(FIRST_OPEN_TOC_WAIT_MS) { tree.await() }
                        ?: TocNavigation.contentsTree(book.chapters, emptyList())
                    val (chapterIndex, charOffset) = TocNavigation.firstOpenPosition(book.chapters, opening)
                    load(book, chapterIndex, charOffset)
                }
            }
            launch { positions.observe(bookId).collect { saved = it } }
            launch { listen.collect { followChapter(it) } }
        }
        // Audio started from outside while in READ (notification, headset, "Listen from here"): show it, once.
        viewModelScope.launch {
            var wasActive = listen.value.active
            listen.collect { l ->
                externalStartMode(_mode.value, wasActive, l.active)?.let { _mode.value = it }
                wasActive = l.active
            }
        }
    }

    /** A reader visit begins: open in the mode [entryMode] picks for how this book is playing now. */
    fun enterReader() {
        val l = listen.value
        _mode.value = entryMode(_mode.value.takeIf { modeChosen }, l.active, l.status == PlaybackStatus.PAUSED)
        modeChosen = true
    }

    /**
     * The mode bar. Into READ this pauses (the same `pause()` as the dock: no reload, the ring kept) after landing the
     * text on the sentence heard where [modeTransition] says so. No switch ever starts audio.
     */
    fun setMode(to: ReaderMode) {
        val from = _mode.value
        if (from == to) return
        val l = listen.value
        val t = modeTransition(from, to, l.active, heard = l.engaged && l.current != null, follow = _state.value.follow)
        if (t.anchorOnHeard) anchorOnHeard()
        if (t.pause) controller.pause()
        modeChosen = true
        _mode.value = to
    }

    /**
     * Lands the text on the sentence heard: in this chapter as a restore (the list scrolls, the pager turns), in
     * another as a load at that sentence. Follow is on again, so "Return to audio" has nothing to return to.
     */
    private fun anchorOnHeard() {
        val ref = listen.value.current ?: return
        val st = _state.value
        val book = st.book ?: return
        _state.update { it.copy(follow = true) }
        val chapter = st.chapter
        if (chapter != null && ref.chapterIndex == st.chapterIndex) {
            val start = chapter.segments.getOrNull(ref.segmentIndex)?.start ?: return
            anchorOffset = start
            _state.update { it.copy(restore = restoreTarget(chapter, start), selectedSegment = null) }
        } else if (advancing != ref.chapterIndex) {
            viewModelScope.launch { loadAt(book, ref) }
        }
    }

    /**
     * The sentence the Listen stage acts on (bookmark, quote): the one heard or last spoken when it is in the shown
     * chapter, else the reading anchor. Null without a chapter or text.
     */
    fun heardSegment(): Int? {
        val st = _state.value
        val chapter = st.chapter ?: return null
        val ref = lastSpoken(chapter)?.takeIf { it.chapterIndex == st.chapterIndex }
        return ref?.segmentIndex?.takeIf { it in chapter.segments.indices }
            ?: chapter.segmentIndexAt(anchorOffset).takeIf { it >= 0 }
    }

    /** The Listen stage's quote button: the sentence action sheet, as a long-press would open it. */
    fun openSentenceActions(segmentIndex: Int) {
        val chapter = _state.value.chapter ?: return
        if (segmentIndex in chapter.segments.indices) _state.update { it.copy(actionSegment = segmentIndex) }
    }

    fun openChapter(index: Int) {
        val st = _state.value
        val book = st.book ?: return
        if (index !in book.chapters.indices) return
        if (st.error != null && index == st.chapterIndex) {
            // "Try again" on an unreadable chapter: the same place again, and nothing is written over the saved one.
            _state.update { it.copy(error = null) }
            viewModelScope.launch { load(book, index, failedOffset) }
            return
        }
        // The cover page is shown when asked for ("Previous chapter" from the first chapter); other textless items
        // give way to the nearest text.
        val target = if (index == _cover.value) index else ReadableChapters.landing(book.chapters, index)
        if (target == st.chapterIndex) return
        // Browsing to another chapter while listening is a manual departure: stop following.
        if (listen.value.active) _state.update { it.copy(follow = false) } else write(target, 0, PositionSource.JUMP)
        viewModelScope.launch { load(book, target, 0) }
    }

    /** Tap → segment; tapping the selected segment again clears the selection. */
    fun onTap(blockIndex: Int, localOffset: Int) {
        val chapter = _state.value.chapter ?: return
        val seg = segmentAtBlockOffset(chapter, blockIndex, localOffset) ?: return
        _state.update { it.copy(selectedSegment = if (it.selectedSegment == seg) null else seg) }
    }

    /** v1.2: long-press → that sentence becomes the anchor (Play starts there) and its action sheet opens. */
    fun onLongPress(blockIndex: Int, localOffset: Int) {
        val chapter = _state.value.chapter ?: return
        val seg = segmentAtBlockOffset(chapter, blockIndex, localOffset) ?: return
        _state.update { it.copy(selectedSegment = seg, actionSegment = seg) }
    }

    fun closeSentenceActions() = _state.update { it.copy(actionSegment = null) }

    /**
     * v1.4 rc2 §13.2 "Listen from here": play from sentence [segmentIndex] of the displayed chapter. The index comes
     * from the long-press (`segmentAtBlockOffset`), so a paragraph continued from the previous page names the right
     * sentence. It is §3.1 rule 1 (the anchor wins), and the reader follows the voice from there.
     */
    fun listenFrom(segmentIndex: Int) {
        val st = _state.value
        val chapter = st.chapter ?: return
        if (segmentIndex !in chapter.segments.indices) return
        _state.update { it.copy(selectedSegment = null, actionSegment = null, follow = true) }
        controller.play(bookId, SegmentRef(st.chapterIndex, segmentIndex))
    }

    /** v1.2: the long-pressed sentence's text (copy, pronunciation preview). */
    fun sentenceText(segmentIndex: Int): String? {
        val chapter = _state.value.chapter ?: return null
        val seg = chapter.segments.getOrNull(segmentIndex) ?: return null
        return chapter.text.substring(seg.start, seg.end).trim()
    }

    fun toggleBookmark(segmentIndex: Int) {
        val target = target(segmentIndex) ?: return
        viewModelScope.launch { bookmarkRepository.toggleBookmark(target) }
    }

    fun saveQuote(segmentIndex: Int, note: String?) {
        val target = target(segmentIndex) ?: return
        viewModelScope.launch { bookmarkRepository.saveQuote(target, note) }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { bookmarkRepository.delete(id) }
    }

    /** The saved rows on one sentence of the displayed chapter (matched by start offset, CLAUDE.md: offsets persist). */
    fun savedOn(segmentIndex: Int, kind: String): BookmarkEntity? {
        val st = _state.value
        val seg = st.chapter?.segments?.getOrNull(segmentIndex) ?: return null
        return bookmarks.value.firstOrNull { it.kind == kind && it.chapterIndex == st.chapterIndex && it.charOffset == seg.start }
    }

    /**
     * v1.2: open [jump]'s chapter at its offset, with that sentence as the anchor. Like a chapter pick, it is a
     * manual departure while listening (follow off) and a JUMP position otherwise.
     */
    fun jumpTo(jump: ReaderJump) {
        val book = _state.value.book
        if (book == null) {
            pendingJump = jump
            return
        }
        if (jump.chapterIndex !in book.chapters.indices) return
        if (listen.value.active) _state.update { it.copy(follow = false) } else write(jump.chapterIndex, jump.charOffset, PositionSource.JUMP)
        viewModelScope.launch {
            load(book, jump.chapterIndex, jump.charOffset)
            val chapter = _state.value.chapter?.takeIf { it.chapterIndex == jump.chapterIndex } ?: return@launch
            val seg = chapter.segmentIndexAt(jump.charOffset)
            if (seg >= 0) _state.update { it.copy(selectedSegment = seg) }
        }
    }

    private fun target(segmentIndex: Int): SentenceTarget? {
        val st = _state.value
        val book = st.book ?: return null
        val chapter = st.chapter ?: return null
        val seg = chapter.segments.getOrNull(segmentIndex) ?: return null
        return SentenceTarget(
            bookId = bookId,
            bookTitle = book.title,
            chapterIndex = st.chapterIndex,
            sentenceIndex = segmentIndex,
            charOffset = seg.start,
            chapterTitle = book.chapters.getOrNull(st.chapterIndex)?.title,
            sentenceText = chapter.text.substring(seg.start, seg.end),
        )
    }

    /**
     * v1.4 rc3 §14.1: a Contents tree entry, in both modes and also within the shown chapter. Like a chapter pick it is
     * a manual departure while listening (follow off, "Return to audio") and a JUMP position otherwise; unlike a
     * search hit or a bookmark it selects no sentence.
     */
    fun openContentsEntry(chapterIndex: Int, charOffset: Int) {
        val book = _state.value.book ?: return
        if (chapterIndex !in book.chapters.indices) return
        // A book's own TOC may list its blank cover; that entry opens the first text after it.
        val (index, offset) = if (chapterIndex == _cover.value) chapterIndex to 0 else ReadableChapters.landing(book.chapters, chapterIndex, charOffset)
        if (listen.value.active) _state.update { it.copy(follow = false) } else write(index, offset, PositionSource.JUMP)
        viewModelScope.launch { load(book, index, offset) }
    }

    /** Called 800 ms after a user scroll settles, and on Activity stop if a scroll is still unsaved (§3.1). */
    fun onViewportSettled(viewport: Viewport) {
        val chapter = _state.value.chapter ?: return
        if (listen.value.active) return // while playing, TTS owns the position
        // A small nudge must not overwrite the listening position: wait until the last spoken segment left the viewport.
        val spoken = lastSpoken(chapter)
        if (spoken != null && spoken in VisibleBlocks(chapter, viewport.visibleBlocks)) return
        write(_state.value.chapterIndex, anchorOffset(chapter, viewport), PositionSource.MANUAL)
    }

    /**
     * v1.4 §3.1: swiping left past the first page opens the previous chapter at its last page. Same semantics as
     * [openChapter]: a manual departure while listening (follow off), otherwise a JUMP position, here at the start of
     * the chapter's last sentence. The anchor is the chapter end, which every pagination puts on its last page.
     */
    fun openChapterAtEnd(index: Int) {
        val st = _state.value
        val book = st.book ?: return
        if (index !in book.chapters.indices || st.error != null) return
        // Going backwards, a textless spine item gives way to the readable chapter before it.
        val cover = _cover.value
        val target = if (ReadableChapters.canShow(book.chapters, index, cover)) index else ReadableChapters.previous(book.chapters, index, cover) ?: return
        if (target == st.chapterIndex) return
        val listening = listen.value.active
        if (listening) _state.update { it.copy(follow = false) }
        viewModelScope.launch {
            val chapter = load(book, target, Int.MAX_VALUE) ?: return@launch
            if (!listening) write(target, chapter.segments.lastOrNull()?.start ?: 0, PositionSource.JUMP)
        }
    }

    /**
     * v1.4 §3.3: the VERTICAL list reports the sentence at its restore gap. Ignored while a restore is pending (the
     * list has not been positioned yet, or it belongs to the chapter being left).
     */
    fun onVerticalAnchor(chapterIndex: Int, offset: Int) {
        val st = _state.value
        if (st.chapter == null || st.chapterIndex != chapterIndex || st.restore != null) return
        anchorOffset = offset
    }

    /** v1.4 §3.3: the pager settled on [pageIndex] of [slices] (any settle: user, voice or landing). */
    fun onPageShown(chapterIndex: Int, slices: List<PageSlice>, pageIndex: Int) {
        val st = _state.value
        val chapter = st.chapter ?: return
        if (st.chapterIndex != chapterIndex || st.restore != null) return
        anchorOffset = anchorAfterSettle(chapter, slices, pageIndex, anchorOffset)
    }

    /**
     * v1.4 §3.1: 800 ms after the user settles on [page] (and on Activity stop if still unsaved), the HORIZONTAL twin
     * of [onViewportSettled] with the same guards: no write while listening, and a TTS position whose sentence is
     * still on this page is kept. Writes the first sentence that starts on the page, else the page start.
     */
    fun onPageSettled(chapterIndex: Int, page: PageSlice) {
        val st = _state.value
        val chapter = st.chapter ?: return
        if (st.chapterIndex != chapterIndex) return
        if (listen.value.active) return
        val spoken = lastSpoken(chapter)
        if (spoken != null && spoken.chapterIndex == chapterIndex && segmentOnPage(chapter, spoken.segmentIndex, page)) return
        write(chapterIndex, firstSentenceStartOn(chapter, page), PositionSource.MANUAL)
    }

    /**
     * v1.4 §3.1: the page-flip mode changed while this chapter is shown. Playback keeps running; the new view lands
     * on the audible sentence while listening, else on the anchor. VERTICAL gets it as a restore target, which its
     * RestoreEffect applies like any other; HORIZONTAL paginates and lands on [anchorOffset].
     */
    fun onPageFlipModeChanged(mode: PageFlipMode) {
        val st = _state.value
        val chapter = st.chapter ?: return
        val l = listen.value
        anchorOffset = modeSwitchAnchor(chapter, anchorOffset, l.active, l.current)
        if (mode == PageFlipMode.VERTICAL) _state.update { it.copy(restore = restoreTarget(chapter, anchorOffset)) }
    }

    /**
     * v1.4 rc2 §13.1: audible ms already heard of sentence [ref]; 0 while the clock has not seen [ref] yet (the
     * sentence has only just become audible).
     */
    fun sentenceElapsedMs(ref: SegmentRef): Long =
        if (ref == clockRef) sentenceClock.elapsedMs(SystemClock.elapsedRealtime()) else 0L

    /**
     * v1.4 rc2 §13.1: every estimated mid-sentence turn for the sentence `[segStart, segEnd)` at the user's [speed],
     * one per page boundary of [slices] inside it, in order. Empty when the sentence is on one page. The rate was
     * measured against the engine's tempo (spec v3 §5.5), so the estimate runs at that tempo too.
     */
    fun splitTurns(slices: List<PageSlice>, segStart: Int, segEnd: Int, speed: Float): List<PageTurn> {
        val tempo = ProsodyPlanner.calibrateTempo(speed, settings.value.prosodyPreset)
        return turnScheduler.turnsFor(slices, segStart, segEnd, tempo)
    }

    /**
     * §13.1 calibration: a sentence heard without interruption into its successor teaches the reading rate. Only a
     * sentence of the displayed chapter can be measured in characters (the only ChapterText held here).
     */
    private fun calibrate(done: CompletedSentence) {
        val chapter = _state.value.chapter?.takeIf { it.chapterIndex == done.ref.chapterIndex } ?: return
        val seg = chapter.segments.getOrNull(done.ref.segmentIndex) ?: return
        val language = _state.value.book?.language ?: return
        // Spec v3: the measured time runs to the next sentence, so it holds this one's planned trailing pause, planned
        // here exactly as the producer did, with the prosody it was heard with; only the speech before it is reading
        // time, at the tempo it was spoken.
        val context = SegmentContext.of(chapter, done.ref.segmentIndex)
        val plan = ProsodyPlanner.plan(context, language, done.preset, done.userSpeed, done.pauseScale)
        val pauseMs = plan.trailingPauseMs
        turnScheduler.recordSentence(seg.end - seg.start, done.audibleMs, done.speed, pauseMs.toLong())
    }

    /** A user drag (never a programmatic scroll) during playback stops following the voice. */
    fun onUserDrag() {
        if (listen.value.active) _state.update { it.copy(follow = false) }
    }

    /** The "Return to audio" chip: follow again, loading the voice's chapter if the reader is elsewhere. */
    fun returnToAudio() {
        _state.update { it.copy(follow = true) }
        followChapter(listen.value)
    }

    /**
     * v1.4: ListenBar's big button in HORIZONTAL. The page is the viewport: rule 2 (the last spoken sentence) applies
     * when that sentence is on [page], and the viewport anchor is the first sentence starting on it.
     */
    fun onPlayPausePage(page: PageSlice?) {
        if (listen.value.active) {
            controller.pause()
            return
        }
        if (playFromCover()) return
        val st = _state.value
        val chapter = st.chapter ?: return
        val anchor = st.selectedSegment?.let { SegmentRef(st.chapterIndex, it) }
        val pageAnchor = SegmentRef(
            st.chapterIndex,
            page?.let { chapter.segmentIndexAt(firstSentenceStartOn(chapter, it)) }?.coerceAtLeast(0) ?: 0,
        )
        val spoken = lastSpoken(chapter)?.takeIf { it.chapterIndex == st.chapterIndex && page != null && segmentOnPage(chapter, it.segmentIndex, page) }
        val visible = page?.let { VisibleBlocks(chapter, pageBlocks(chapter, it)) }
        val from = resolvePlayStart(anchor, spoken, visible, pageAnchor)
        _state.update { it.copy(selectedSegment = null, follow = true) }
        controller.play(bookId, from)
    }

    /** ListenBar's big button: pause while active, otherwise resolve where to start (§3.1) and play. */
    fun onPlayPause(viewport: Viewport?) {
        if (listen.value.active) {
            controller.pause()
            return
        }
        if (playFromCover()) return
        val st = _state.value
        val chapter = st.chapter ?: return
        val anchor = st.selectedSegment?.let { SegmentRef(st.chapterIndex, it) }
        val viewportAnchor = SegmentRef(
            st.chapterIndex,
            viewport?.let { chapter.segmentIndexAt(anchorOffset(chapter, it)) }?.coerceAtLeast(0) ?: 0,
        )
        val from = resolvePlayStart(anchor, lastSpoken(chapter), viewport?.let { VisibleBlocks(chapter, it.visibleBlocks) }, viewportAnchor)
        _state.update { it.copy(selectedSegment = null, follow = true) }
        controller.play(bookId, from)
    }

    /**
     * v1.4.0 polish: Play on the cover page starts at the first sentence of the first real chapter, here in the
     * reader, so the playback core is never asked to speak a textless item. Follow is on, so the reader turns to it.
     */
    private fun playFromCover(): Boolean {
        val st = _state.value
        val book = st.book ?: return false
        val from = ReadableChapters.playStartFromCover(book.chapters, st.chapterIndex, _cover.value) ?: return false
        _state.update { it.copy(selectedSegment = null, follow = true) }
        controller.play(bookId, from)
        return true
    }

    /** The cover page's picture, decoded once per reader on IO at most [CoverDecoder.MAX_EDGE_PX]; null if it fails. */
    suspend fun coverImage(): ImageBitmap? {
        val decode = coverDecode ?: viewModelScope.async(Dispatchers.IO) {
            coverSource?.let { source -> runCatching { source()?.let(CoverDecoder::decode) }.getOrNull() }
        }.also { coverDecode = it }
        return decode.await()
    }

    /**
     * Whether spine 0 is a cover page: textless, before the first text ([ReadableChapters.coverCandidate]), with a
     * picture this device decodes: the image its own XHTML draws, the OPF's cover image, else the thumbnail made at
     * import. Only the header is decoded here; [coverImage] decodes the picture when the page is first shown.
     */
    private suspend fun detectCover(book: Book): Int? = withContext(Dispatchers.IO) {
        val candidate = ReadableChapters.coverCandidate(book.chapters) ?: return@withContext null
        // v1.6: never opened as a zip when it is a PDF; a PDF's cover page shows its page-1 thumbnail.
        val epub = epubFile()
        val sources = buildList<() -> ByteArray?> {
            if (epub != null) {
                for (href in BookIndexer.coverImageCandidates(epub, book.chapters[candidate])) {
                    add { EpubArchive(epub).use { it.readBytes(href) } }
                }
            }
            book.coverPath?.let(::File)?.takeIf { it.isFile }?.let { thumbnail -> add { thumbnail.readBytes() } }
        }
        val source = sources.firstOrNull { read -> runCatching { read()?.let(CoverDecoder::decodable) }.getOrNull() == true }
            ?: return@withContext null
        coverSource = source
        candidate
    }

    /** The book's stored file when it is an EPUB; null for a PDF, a pending book or a missing file. */
    private suspend fun epubFile(): File? =
        books.filePath(bookId)?.let(::File)?.takeIf { it.isFile && BookFormat.ofStoredFile(it) == BookFormat.EPUB }

    fun skip(delta: Int) {
        if (listen.value.engaged) controller.skip(delta)
    }

    /** A4 Rhythm: saved in Settings; AppContainer hands it to playback, which restarts the sentence with it. */
    fun setProsodyPreset(preset: ProsodyPreset) = updateSettings { it.copy(prosodyPreset = preset) }

    fun setReaderTheme(theme: ReaderTheme) = updateSettings { it.copy(readerTheme = theme) }

    /** Speed sheet: applies now (restarting the sentence) and becomes the default for later books. */
    fun setSpeed(speed: Float) {
        controller.setSpeed(speed)
        updateSettings { it.copy(speed = speed) }
    }

    /** Voice sheet: saved for this engine and the book's language only, and applied at the current sentence. */
    fun setVoice(voiceId: Int) {
        val choice = voice.value ?: return
        viewModelScope.launch {
            settingsRepository.update { it.withVoice(choice.kind, choice.language, voiceId.coerceIn(0, choice.count - 1)) }
            onVoiceChanged()
        }
    }

    fun setSleepTimer(timer: SleepTimer?) = controller.setSleepTimer(timer)

    fun restoreDone() = _state.update { it.copy(restore = null) }

    fun setFontScale(delta: Float) = updateSettings { it.copy(fontScale = (it.fontScale + delta).coerceIn(0.7f, 2.0f)) }

    fun setLineHeight(delta: Float) = updateSettings { it.copy(lineHeight = (it.lineHeight + delta).coerceIn(1.0f, 2.2f)) }

    /**
     * §3.1 lastSpoken = state.current ?: savedPosition.takeIf { source == TTS }, as a ref in [chapter] when it is
     * the displayed one (a saved offset in another chapter cannot be visible, so it does not matter there).
     */
    fun lastSpoken(chapter: ChapterText): SegmentRef? {
        listen.value.current?.let { return it }
        val p = saved?.takeIf { it.source == PositionSource.TTS && it.chapterIndex == chapter.chapterIndex } ?: return null
        return chapter.segmentIndexAt(p.charOffset).takeIf { it >= 0 }?.let { SegmentRef(chapter.chapterIndex, it) }
    }

    private fun listenState(s: PlaybackState, timer: SleepTimer?): ListenState =
        if (s.bookId != bookId) {
            ListenState(engine = s.engine)
        } else {
            ListenState(s.status, s.current, s.engine, s.error?.name, s.degraded, s.sleepAtMillis, timer)
        }

    /** §3.1: when playback crosses into another chapter, the reader loads it if follow is on. */
    private fun followChapter(s: ListenState) {
        val st = _state.value
        val book = st.book ?: return
        val current = s.current ?: return
        if (!s.active || !st.follow || current.chapterIndex == st.chapterIndex || advancing == current.chapterIndex) return
        advancing = current.chapterIndex
        viewModelScope.launch {
            loadAt(book, current)
            advancing = null
        }
    }

    private fun anchorOffset(chapter: ChapterText, viewport: Viewport): Int {
        val lineStart = viewport.layout?.let { it.getLineStart(it.getLineForVerticalPosition(viewport.scrollOffsetInBlock.toFloat())) }
        return viewportAnchorOffset(chapter, viewport.firstBlock, lineStart)
    }

    /** v1.4: reader preferences (font, page turning, brightness) are plain settings edits made from the sheets. */
    fun updateSettings(transform: (Settings) -> Settings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    private suspend fun loadAt(book: Book, ref: SegmentRef) {
        val offset = runCatching { cache.get(book, ref.chapterIndex).segments.getOrNull(ref.segmentIndex)?.start }.getOrNull()
        load(book, ref.chapterIndex, offset ?: 0)
    }

    /**
     * Loads chapter [requestedIndex] with [requestedOffset] as its restore target and anchor, or, for a textless spine
     * item, the readable chapter [ReadableChapters.landing] picks, from its top; null when it cannot be read.
     */
    private suspend fun load(book: Book, requestedIndex: Int, requestedOffset: Int): ChapterText? {
        // The last line of defence: whatever asked, a textless spine item other than the cover page is never shown
        // while the book has text.
        val (index, charOffset) = if (ReadableChapters.canShow(book.chapters, requestedIndex, _cover.value)) {
            requestedIndex to requestedOffset
        } else {
            ReadableChapters.landing(book.chapters, requestedIndex, requestedOffset)
        }
        val chapter = try {
            cache.get(book, index)
        } catch (e: Exception) {
            // The cause is for the log; the screen shows a localized message and a way back.
            Log.w(TAG, "Cannot open chapter $index: ${e.message}")
            failedOffset = charOffset
            _state.update { it.copy(book = book, chapterIndex = index, chapter = null, restore = null, error = ReaderError.ChapterUnreadable) }
            return null
        }
        // Set before the state: a view that sees the new chapter must also see its anchor (an offset past the end,
        // from openChapterAtEnd, is the chapter end, i.e. the last page).
        anchorOffset = charOffset.coerceIn(0, chapter.text.length)
        _state.update {
            ReaderUiState(
                book = book,
                chapterIndex = index,
                chapter = chapter,
                restore = restoreTarget(chapter, charOffset),
                follow = it.follow,
            )
        }
        return chapter
    }

    private fun write(chapterIndex: Int, charOffset: Int, source: PositionSource) {
        // Never a position on a textless item (the cover page): it has no sentence to resume or play, so the saved
        // place stays the last real one and a reopen lands on text.
        val chapters = _state.value.book?.chapters
        if (chapters != null && !ReadableChapters.hasText(chapters.getOrNull(chapterIndex))) return
        val position = ReadingPosition(bookId, chapterIndex, charOffset, source, System.currentTimeMillis())
        saved = position
        positions.saveNow(position)
    }

    /** What [speaker] reads of the cast store. */
    private data class CastView(
        val bookMode: VoiceCastMode?,
        val narratorVoice: Int?,
        val characters: Map<Long, SpeakerCharacter>,
        val spans: Map<SegmentRef, List<SentenceSpeaker>>,
    ) {
        companion object {
            val EMPTY = CastView(null, null, emptyMap(), emptyMap())
        }
    }

    private companion object {
        const val TAG = "ReaderViewModel"
        const val FIRST_OPEN_TOC_WAIT_MS = 500L
    }
}
