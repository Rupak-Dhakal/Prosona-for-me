package app.dinle

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import app.dinle.backup.BackupRepository
import app.dinle.backup.BackupService
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackController
import app.dinle.core.tts.PlaybackStatus
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.ContentHashBackfill
import app.dinle.data.AccentPalette
import app.dinle.data.AppTheme
import app.dinle.data.ModelRepository
import app.dinle.data.PositionRepository
import app.dinle.data.SettingsRepository
import app.dinle.data.cast.CastAnalysisBackfill
import app.dinle.data.cast.CastRepository
import app.dinle.data.db.DinleDatabase
import app.dinle.data.db.MIGRATION_1_2
import app.dinle.data.db.MIGRATION_2_3
import app.dinle.data.db.MIGRATION_3_4
import app.dinle.data.db.MIGRATION_4_5
import app.dinle.data.repository.BookmarkRepository
import app.dinle.data.repository.PronunciationRepository
import app.dinle.data.repository.ReadingStatsRepository
import app.dinle.data.repository.ShelfRepository
import app.dinle.fonts.CustomFontRepository
import app.dinle.fonts.CustomFontValidator
import app.dinle.fonts.TypefaceProbe
import app.dinle.importer.EpubImporter
import app.dinle.importer.ModelImporter
import app.dinle.importer.PdfBoxDocumentReader
import app.dinle.importer.PdfImporter
import app.dinle.locale.AppLocaleController
import app.dinle.playback.AudioTrackSink
import app.dinle.playback.CastDefaults
import app.dinle.playback.CastPlanner
import app.dinle.playback.DeviceSignals
import app.dinle.playback.PlaybackEngine
import app.dinle.playback.ResourceGovernor
import app.dinle.playback.SpeechPrep
import app.dinle.stats.ReadingSessionTracker
import app.dinle.tts.EngineManager
import app.dinle.tts.EspeakPhonemizer
import app.dinle.tts.SpeechPreview
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Manual DI (PLAN A3): every app-wide singleton is created lazily here, and every edge is explicit. */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    /** Outlives screens, so debounced writes (positions) are not lost on navigation. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: DinleDatabase by lazy {
        // Explicit migrations, never a destructive fallback (books, places, voices, quotes and rules must survive).
        Room.databaseBuilder(appContext, DinleDatabase::class.java, DinleDatabase.NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .build()
    }

    val bookRepository: BookRepository by lazy { BookRepository(database.bookDao()) }
    val positionRepository: PositionRepository by lazy { PositionRepository(database.positionDao(), appScope) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext) }

    /**
     * v1.5.2 §2.2: the app theme, null until DataStore's first read. Kept hot for the process so a recreated Activity
     * (rotation, a dark-mode switch) has it on its first frame instead of drawing one blank frame.
     */
    val appTheme: StateFlow<AppTheme?> by lazy {
        settingsRepository.settings.map { it.appTheme }.distinctUntilChanged().stateIn(appScope, SharingStarted.Eagerly, null)
    }

    /** v1.6.1: the accent palette, null until DataStore's first read and kept hot for the same reason as [appTheme]. */
    val accentPalette: StateFlow<AccentPalette?> by lazy {
        settingsRepository.settings.map { it.accentPalette }.distinctUntilChanged().stateIn(appScope, SharingStarted.Eagerly, null)
    }
    /** v1.4 spec §4.2: imported reader fonts; the import staging lives in the cache, emptied by DinleApp at start. */
    val customFontRepository: CustomFontRepository by lazy {
        CustomFontRepository(
            fontsDir = File(appContext.filesDir, "fonts"),
            tempDir = File(appContext.cacheDir, "font_import"),
            settings = settingsRepository,
            validator = CustomFontValidator(probe = TypefaceProbe::canLoad),
        )
    }
    val shelfRepository: ShelfRepository by lazy { ShelfRepository(database.shelfDao()) }
    val readingStatsRepository: ReadingStatsRepository by lazy { ReadingStatsRepository(database.readingSessionDao()) }

    /** v1.2: bookmarks and quotes. */
    val bookmarkRepository: BookmarkRepository by lazy { BookmarkRepository(database.bookmarkDao()) }

    /** v1.2: pronunciation rules; also read by the pre-synthesis seam ([playbackEngine]'s SpeechPrep). */
    val pronunciationRepository: PronunciationRepository by lazy { PronunciationRepository(database.pronunciationRuleDao(), appScope) }

    /** v1.2: the pronunciation editor's "Listen"; idle-only, through EngineManager. */
    val speechPreview: SpeechPreview by lazy {
        SpeechPreview(engineManager, settingsRepository.settings, modelRepository.observeModels(), playback.state)
    }

    /** v1.1 §3.6: counts reading and listening from outside the player. Started by DinleApp. */
    val readingSessionTracker: ReadingSessionTracker by lazy {
        ReadingSessionTracker(appScope, playback.state, bookRepository, positionRepository.observeAll(), readingStatsRepository)
    }
    val appLocaleController: AppLocaleController by lazy { AppLocaleController.create(appContext) }
    val modelRepository: ModelRepository by lazy { ModelRepository(database.modelDao()) }
    val chapterTextCache: ChapterTextCache by lazy { ChapterTextCache(bookRepository, pdfText = pdfImporter::chapterText) }

    /** v1.6 spec §4.2: PDF indexing for [epubImporter]; its cleaned text is cached in files/pdftext/. */
    val pdfImporter: PdfImporter by lazy {
        PdfImporter(
            reader = PdfBoxDocumentReader(),
            textDir = File(appContext.filesDir, "pdftext"),
            coversDir = File(appContext.filesDir, "covers"),
        )
    }

    /** v1.3 spec §3.2: hashes pre-v1.3 EPUBs; started by DinleApp and run again before every export. */
    val contentHashBackfill: ContentHashBackfill by lazy { ContentHashBackfill(bookRepository) }

    /** v1.3: export and restore (spec §5–§7). The Backup screen sees only the [BackupService] interface. */
    val backupService: BackupService get() = backupRepository

    /** The implementation, for the app-start staging cleanup (DinleApp). */
    val backupRepository: BackupRepository by lazy {
        BackupRepository(
            contentResolver = appContext.contentResolver,
            cacheDir = appContext.cacheDir,
            database = database,
            epubImporter = epubImporter,
            contentHashBackfill = contentHashBackfill,
            settingsRepository = settingsRepository,
            fontRepository = customFontRepository,
            positionRepository = positionRepository,
            playback = playback,
            appVersion = BuildConfig.VERSION_NAME,
        )
    }
    val epubImporter: EpubImporter by lazy {
        EpubImporter(
            contentResolver = appContext.contentResolver,
            booksDir = File(appContext.filesDir, "books"),
            coversDir = File(appContext.filesDir, "covers"),
            books = bookRepository,
            positions = positionRepository,
            cache = chapterTextCache,
            // v1.5.0 spec §3.2: a new or re-indexed text is analysed in the background, never blocking the import.
            onTextChanged = { appScope.launch { val _ = runCatching { castAnalysisBackfill.run() } } },
            pdf = pdfImporter,
            // v1.6.2: a re-index (pipeline change) moves bookmarks and quotes along with the reading position.
            bookmarks = bookmarkRepository,
        )
    }

    /** v1.5.0: the voice cast of every book (characters, who speaks where, the user's choices). */
    val castRepository: CastRepository by lazy { CastRepository(database.castDao()) }

    /** v1.5.0 spec §3.2: silent background analysis; started by DinleApp and after every import. */
    val castAnalysisBackfill: CastAnalysisBackfill by lazy {
        CastAnalysisBackfill(
            cast = castRepository,
            findBook = bookRepository::book,
            chapterText = chapterTextCache::read,
            dramaMarkup = chapterTextCache::dramaMarkup,
            defaultVoice = { language -> settingsRepository.settings.first().voiceFor(EngineKind.QUALITY, language) },
            // Never compete with synthesis: wait between chapters while playback is getting or giving audio.
            busy = { playback.state.value.status in CAST_BUSY },
        )
    }

    /** v1.2: the book's pronunciation rules, read right before each sentence (or each speaker's part) is synthesized. */
    private val speechPrep: SpeechPrep by lazy {
        SpeechPrep.pronounced { book -> pronunciationRepository.replacerFor(book.id, book.language) }
    }

    /** v1.5.0 spec §3.3: multi-voice plans for QUALITY sentences. */
    private val castPlanner: CastPlanner by lazy {
        CastPlanner(
            // A default voice changed since the analysis may now be a character's: free it before playing.
            load = { id, narrator ->
                castRepository.ensureNarratorFree(id, narrator)
                castRepository.playbackCast(id)
            },
            stamp = castRepository::stamp,
            generation = { castRepository.generation },
            defaults = { settingsRepository.settings.first().let { CastDefaults(it.defaultVoiceCastMode, it.defaultSkipDramaSpeakerCues) } },
            speech = speechPrep,
        )
    }

    /** Native models live as plain files here (PLAN §3.4): sherpa needs real paths, not SAF URIs. */
    val modelsDir: File get() = File(appContext.filesDir, "models")

    val modelImporter: ModelImporter by lazy { ModelImporter(appContext.contentResolver, modelsDir, modelRepository) }

    val engineManager: EngineManager by lazy {
        EngineManager(
            findModel = modelRepository::get,
            activityManager = appContext.getSystemService(ActivityManager::class.java),
            // Outside models/, so it survives deleting the voice it was copied from.
            phonemizer = EspeakPhonemizer(File(appContext.filesDir, "espeak-ng-data")),
            onVoiceCount = modelRepository::recordVoiceCount,
        )
    }

    /** §3.5: one governor for the app; PlaybackService feeds it [deviceSignals] while the session exists. */
    val governor: ResourceGovernor by lazy {
        // Monotonic: the 120 s hysteresis must not jump with the wall clock.
        ResourceGovernor(clock = SystemClock::elapsedRealtime, headroom = { deviceSignals.headroom() }).also { g ->
            // v1.7.1: the stored policy always reads PREFER_QUALITY (the Save-battery switch is retired); the collector
            // stays so the governor follows DataStore as the single source, should the policy ever change again.
            appScope.launch { settingsRepository.settings.map { it.governorMode }.distinctUntilChanged().collect(g::setMode) }
        }
    }
    val deviceSignals: DeviceSignals by lazy { DeviceSignals(appContext, governor) }

    /** The one PlaybackController (§3.3), as seen by the UI and the MediaSession. */
    val playback: PlaybackController get() = playbackEngine

    /**
     * The controller's implementation, for what the contract does not carry (Auto-Eco events, the sleep timer).
     * App-scoped so the UI and the MediaSession share it. Its actor runs on Main.immediate: commands from the UI
     * and from media buttons are handled in order on one thread.
     */
    val playbackEngine: PlaybackEngine by lazy {
        PlaybackEngine(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            host = engineManager,
            sink = AudioTrackSink(),
            findBook = bookRepository::book,
            chapterText = chapterTextCache::get,
            settings = { settingsRepository.settings.first() },
            installedModels = { modelRepository.observeModels().first() },
            positions = positionRepository,
            // Only a user pick (save = true) reaches this; v1.7.1 has no engine picker, and SettingsRepository
            // normalizes the stored engine back to the main voice, so the safety net can never strand anyone.
            saveEngineChoice = { kind -> settingsRepository.update { it.copy(engine = kind) } },
            governor = governor,
            // v1.2 spec §2.2: the book's pronunciation rules, read right before each sentence is synthesized.
            speechPrep = speechPrep,
            cast = castPlanner,
        ).also { e ->
            // Spec v3 §6: a preset or pause-scale change is heard from the current sentence, without a reload.
            appScope.launch {
                settingsRepository.settings.map { it.prosodyPreset to it.pauseScale }.distinctUntilChanged()
                    .collect { (preset, pauseScale) -> e.setProsody(preset, pauseScale) }
            }
        }
    }

    private companion object {
        val CAST_BUSY: Set<PlaybackStatus> = setOf(PlaybackStatus.PREPARING, PlaybackStatus.BUFFERING, PlaybackStatus.PLAYING)
    }
}
