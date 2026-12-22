package app.dinle.qa

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dinle.DinleApp
import app.dinle.MainActivity
import app.dinle.R
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.data.AccentPalette
import app.dinle.data.AppLanguage
import app.dinle.data.AppTheme
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState
import app.dinle.qa.ScreenAudit.flatten
import app.dinle.ui.common.ConfirmRemoveDialog
import app.dinle.ui.common.MiniPlayerBar
import app.dinle.ui.common.MiniPlayerItem
import app.dinle.ui.nav.Navigator
import app.dinle.ui.navigation.MainShell
import app.dinle.ui.navigation.MainTab
import app.dinle.ui.reader.ListenBar
import app.dinle.ui.reader.ListenState
import app.dinle.ui.reader.ListeningSheet
import app.dinle.ui.reader.MODE_BAR_LARGE_FONT_SCALE
import app.dinle.ui.reader.MODE_ICON_DP
import app.dinle.ui.reader.MODE_ICON_GAP_DP
import app.dinle.ui.reader.MODE_LABEL_MIN_SP
import app.dinle.ui.reader.MODE_SEGMENT_PADDING_DP
import app.dinle.ui.reader.ReaderMode
import app.dinle.ui.reader.ReaderModeBar
import app.dinle.ui.reader.ReaderViewModel
import app.dinle.ui.reader.VoiceChoice
import app.dinle.ui.settings.SettingsScreen
import app.dinle.ui.theme.DinleTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tracks A1 and A2: every UI language at 1.0x and 2.0x on the tight surfaces, inside the app's real Activity. */
@RunWith(AndroidJUnit4::class)
class LayoutMatrixTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private class Surface(
        val name: String,
        /** On-screen labels from the start edge to the end edge; they swap sides in a right-to-left UI. */
        val fromStart: List<Int> = emptyList(),
        /** Media controls: left to right in every UI. */
        val fromLeft: List<Int> = emptyList(),
        val part: (SemanticsNode) -> SemanticsNode? = { it },
        val shrinks: ((scale: Float) -> ScreenAudit.Shrinks)? = null,
        val content: @Composable (DinleApp) -> Unit,
    )

    @Before
    fun setUp() = QaDevice.setUp()

    @After
    fun tearDown() = QaDevice.reset()

    @Test
    fun everyLanguageAtBothFontScales() {
        val languages = AppLanguage.entries.filter { it.tag != null }
        assertEquals("the brief's 22 languages", 22, languages.size)
        val report = QaReport("layout")
        for (language in languages.filter { QaDevice.languages.isEmpty() || it.tag in QaDevice.languages }) {
            for (scale in listOf(1f, 2f)) auditScreens(language, scale, report)
        }
        report.finish()
    }

    private fun auditScreens(language: AppLanguage, scale: Float, report: QaReport) {
        QaDevice.configure(language, scale)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var shown by mutableStateOf<Surface?>(null)
            var density = Density(1f)
            lateinit var words: (Int) -> String
            scenario.onActivity { activity ->
                val config = activity.resources.configuration
                assertEquals("language", language, AppLanguage.fromLanguageTags(config.locales.toLanguageTags()))
                assertEquals("font scale", scale, config.fontScale, 0.01f)
                assertEquals("direction", language == AppLanguage.AR, config.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
                density = Density(activity.resources.displayMetrics.density, scale)
                words = { id -> activity.getString(id) }
                val app = activity.application as DinleApp
                activity.setContent {
                    DinleTheme(AppTheme.PAPER, AccentPalette.TERRACOTTA) {
                        Surface(Modifier.fillMaxSize()) { shown?.let { key(it.name) { it.content(app) } } }
                    }
                }
            }
            for (surface in SURFACES) {
                shown = surface
                compose.waitForIdle()
                val rtl = language == AppLanguage.AR
                val roots = compose.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
                // A sheet is a window of its own, above the empty Activity.
                val index = roots.indices.maxBy { roots[it].flatten().size }
                val merged = compose.onAllNodes(isRoot()).fetchSemanticsNodes()[index]
                val part = surface.part(roots[index])
                val mergedPart = surface.part(merged)
                val findings = if (part == null || mergedPart == null || part.flatten().size < 3) {
                    listOf("nothing on screen")
                } else {
                    ScreenAudit.layout(part, density, userText = setOf(BOOK.title), shrinks = surface.shrinks?.invoke(scale)) +
                        ScreenAudit.accessibility(mergedPart, density, rtl, alwaysLtr = TRANSPORT.map(words).toSet()) +
                        ScreenAudit.order(mergedPart, surface.fromStart.map(words).let { if (rtl) it.reversed() else it }) +
                        ScreenAudit.order(mergedPart, surface.fromLeft.map(words))
                }
                val root = compose.onAllNodes(isRoot())[index]
                report.record(language.tag!!, scale.toString(), surface.name, findings + QaDevice.accessibilityFindings(compose, root), root)
            }
        }
    }

    private companion object {
        val BOOK = Book(BookId("0123456789abcdef"), "Test", null, BookLanguage.EN, emptyList(), null, 2)
        val TRANSPORT = listOf(R.string.cd_previous_sentence, R.string.cd_play, R.string.cd_pause, R.string.cd_next_sentence)

        val PLAYING = ListenState(PlaybackStatus.PLAYING, engine = EngineKind.QUALITY)

        val SURFACES: List<Surface> = ReaderMode.entries.map { mode ->
            Surface(
                "ReaderModeBar-${mode.name}",
                fromStart = listOf(R.string.reader_mode_listen, R.string.reader_mode_sync, R.string.reader_mode_read),
                shrinks = { scale ->
                    val icon = if (scale >= MODE_BAR_LARGE_FONT_SCALE) 0f else MODE_ICON_DP + MODE_ICON_GAP_DP
                    ScreenAudit.Shrinks(MODE_LABEL_MIN_SP, 2 * MODE_SEGMENT_PADDING_DP + icon)
                },
            ) { AtBottom { ReaderModeBar(mode, onSelect = {}) } }
        } + listOf(
            dock("ListenBar-idle", ListenState(), EngineKind.QUALITY),
            // The widest state: the safety net's label beside a set sleep timer.
            dock("ListenBar-auto", PLAYING.copy(engine = EngineKind.ECO, sleepTimer = SleepTimer.EndOfChapter), EngineKind.ECO, DowngradeReason.THERMAL),
            dock("ListenBar-lowered", PLAYING.copy(degraded = true), EngineKind.QUALITY, DowngradeReason.THERMAL),
            dock("ListenBar-noVoice", ListenState(PlaybackStatus.ERROR, error = PlaybackError.NO_MODEL.name), EngineKind.QUALITY),
            Surface("ListeningSheet") { app ->
                val vm = remember { app.readerViewModel(BOOK.id) }
                ListeningSheet(
                    listen = PLAYING.copy(sleepTimer = SleepTimer.EndOfChapter),
                    runtime = EffectivePlaybackState(effectiveEngine = EngineKind.ECO, downgradeReason = DowngradeReason.THERMAL),
                    prosodyPreset = ProsodyPreset.DEFAULT,
                    speed = 1.2f,
                    voice = VoiceChoice(EngineKind.QUALITY, BookLanguage.EN, count = 10, current = 3),
                    vm = vm,
                    pronunciationRuleCount = 3,
                    onOpenPronunciation = {},
                    onDismiss = {},
                )
            },
            Surface("Settings") { app -> SettingsScreen(app.container, onBack = {}, onLicenses = {}, onModels = {}, onPronunciation = {}) },
            Surface(
                "BottomNav",
                fromStart = listOf(R.string.tab_now, R.string.tab_library, R.string.tab_journal),
                part = { root -> root.flatten().lastOrNull { n -> n.children.count { it.isTab() } == MainTab.entries.size } },
            ) { app -> MainShell(app.container, remember { Navigator() }, MainTab.LIBRARY, onTab = {}, tabStates = rememberSaveableStateHolder()) },
            // A dialog is a window of its own, with a reading order of its own.
            Surface("ConfirmDialog") { _ ->
                ConfirmRemoveDialog(stringResource(R.string.font_delete_title), stringResource(R.string.pending_delete_body), onConfirm = {}, onDismiss = {})
            },
            Surface("MiniPlayer") { _ -> AtBottom { MiniPlayerBar(MiniPlayerItem(BOOK, playing = true), onOpen = {}, onPlayPause = {}) } },
        )

        fun SemanticsNode.isTab(): Boolean = config.getOrNull(SemanticsProperties.Role) == Role.Tab

        fun dock(name: String, listen: ListenState, engine: EngineKind, reason: DowngradeReason = DowngradeReason.NONE): Surface = Surface(
            name,
            fromLeft = listOf(R.string.cd_previous_sentence, if (listen.active) R.string.cd_pause else R.string.cd_play, R.string.cd_next_sentence),
        ) {
            AtBottom {
                ListenBar(listen, engine, speed = 1.2f, chapterProgress = 0.4f, onPlayPause = {}, onSkip = {}, onOpenListening = {}, onOpenModels = {}, downgradeReason = reason)
            }
        }

        @Composable
        fun AtBottom(content: @Composable () -> Unit) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { content() }
        }
    }
}

/** As ReaderScreen builds it. */
internal fun DinleApp.readerViewModel(id: BookId): ReaderViewModel = with(container) {
    ReaderViewModel(
        id, bookRepository, positionRepository, chapterTextCache, epubImporter, settingsRepository,
        playback, playbackEngine.events, playbackEngine.sleepTimer, modelRepository.observeModels(), playbackEngine::voiceChanged,
        bookmarkRepository, pronunciationRepository, runtime = playbackEngine.runtimeState, castRepository = castRepository,
    )
}
