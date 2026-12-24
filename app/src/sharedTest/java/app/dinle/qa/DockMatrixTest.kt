package app.dinle.qa

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.dinle.MainActivity
import app.dinle.R
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.data.AccentPalette
import app.dinle.data.AppLanguage
import app.dinle.data.AppTheme
import app.dinle.playback.DowngradeReason
import app.dinle.qa.ScreenAudit.flatten
import app.dinle.ui.reader.ListenBar
import app.dinle.ui.reader.ListenState
import app.dinle.ui.theme.DinleTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * The dock's crowded states, which [LayoutMatrixTest] only samples: every error it can show and every voice name beside
 * a set sleep timer, in every UI language, at 1.0x, just under the two-row threshold, and at 2.0x. Nothing may be cut,
 * and no state may change the dock's height.
 */
@RunWith(AndroidJUnit4::class)
class DockMatrixTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private class State(val name: String, val listen: ListenState, val reason: DowngradeReason = DowngradeReason.NONE)

    @Before
    fun setUp() = QaDevice.setUp()

    @After
    fun tearDown() = QaDevice.reset()

    @Test
    fun everyMessageAndEveryVoiceNameIsWholeInADockOfOneHeight() {
        val report = QaReport("dock")
        for (language in AppLanguage.entries.filter { it.tag != null && (QaDevice.languages.isEmpty() || it.tag in QaDevice.languages) }) {
            for (scale in SCALES) audit(language, scale, report)
        }
        report.finish()
    }

    private fun audit(language: AppLanguage, scale: Float, report: QaReport) {
        QaDevice.configure(language, scale)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var shown by mutableStateOf(IDLE)
            var density = Density(1f)
            lateinit var words: (Int) -> String
            scenario.onActivity { activity ->
                assertEquals("font scale", scale, activity.resources.configuration.fontScale, 0.01f)
                density = Density(activity.resources.displayMetrics.density, scale)
                words = { id -> activity.getString(id) }
                activity.setContent {
                    DinleTheme(AppTheme.PAPER, AccentPalette.TERRACOTTA) {
                        Surface(Modifier.fillMaxSize()) {
                            Box(contentAlignment = Alignment.BottomCenter) {
                                Box(Modifier.testTag(DOCK)) {
                                    key(shown.name) {
                                        ListenBar(
                                            shown.listen, shown.listen.engine ?: EngineKind.QUALITY, speed = 1.2f, chapterProgress = 0.4f,
                                            onPlayPause = {}, onSkip = {}, onOpenListening = {}, onOpenModels = {}, downgradeReason = shown.reason,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            var height = 0
            for (state in STATES) {
                shown = state
                compose.waitForIdle()
                val root = compose.onNodeWithTag(DOCK)
                val merged = root.fetchSemanticsNode()
                val unmerged = compose.onNodeWithTag(DOCK, useUnmergedTree = true).fetchSemanticsNode()
                if (state === IDLE) height = merged.size.height
                val transport = listOf(R.string.cd_previous_sentence, if (state.listen.active) R.string.cd_pause else R.string.cd_play, R.string.cd_next_sentence).map(words)
                val texts = unmerged.flatten().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                val sleep = state.listen.sleepTimer == SleepTimer.EndOfChapter && words(R.string.dock_sleep_chapter_end) !in texts
                val findings = ScreenAudit.layout(unmerged, density) +
                    ScreenAudit.accessibility(merged, density, language == AppLanguage.AR, alwaysLtr = transport.toSet()) +
                    ScreenAudit.order(merged, transport) +
                    listOfNotNull(
                        "the dock is ${merged.size.height} px high, not $height".takeIf { merged.size.height != height },
                        "the sleep timer's label is gone".takeIf { sleep },
                    )
                report.record(language.tag!!, scale.toString(), state.name, findings, root)
            }
        }
    }

    private companion object {
        const val DOCK = "dock"
        val SCALES = listOf(1f, 1.15f, 1.29f, 1.3f, 2f)
        val IDLE = State("idle", ListenState())

        /** The longest a 12-hour clock gets. */
        val LATE: Long = Calendar.getInstance().apply { set(2026, Calendar.JANUARY, 1, 22, 48, 0) }.timeInMillis

        val VOICES = listOf(
            State("main", ListenState(PlaybackStatus.PLAYING, engine = EngineKind.QUALITY)),
            State("lowered", ListenState(PlaybackStatus.PLAYING, engine = EngineKind.QUALITY, degraded = true), DowngradeReason.THERMAL),
            State("lighter", ListenState(PlaybackStatus.PLAYING, engine = EngineKind.ECO)),
            State("auto", ListenState(PlaybackStatus.PLAYING, engine = EngineKind.ECO), DowngradeReason.THERMAL),
        )

        val STATES: List<State> = listOf(IDLE) +
            VOICES.flatMap { v ->
                listOf(
                    v,
                    State("${v.name}-chapterEnd", v.listen.copy(sleepTimer = SleepTimer.EndOfChapter), v.reason),
                    State("${v.name}-clock", v.listen.copy(sleepTimer = SleepTimer.Minutes(30), sleepAtMillis = LATE), v.reason),
                )
            } +
            PlaybackError.entries.flatMap { e ->
                listOf(
                    State("stopped-$e", ListenState(PlaybackStatus.ERROR, error = e.name)),
                    // "Could not change the voice." and the reason, while the old voice reads on.
                    State("switch-$e", ListenState(PlaybackStatus.PLAYING, engine = EngineKind.QUALITY, error = e.name)),
                )
            }
    }
}
