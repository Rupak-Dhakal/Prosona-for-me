package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineKind.ECO
import app.dinle.core.tts.EngineKind.QUALITY
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.7.1: the safety net's calm notice and the dock pill, from PlaybackEngine.runtimeState alone; nothing is saved. */
class EngineStatusTest {

    private fun playing(
        engine: EngineKind?,
        degraded: Boolean = false,
        reason: DowngradeReason = DowngradeReason.NONE,
    ) = EffectivePlaybackState(effectiveEngine = engine, degraded = degraded, downgradeReason = reason)

    @Test
    fun noNoticeBeforeTheFirstPlayOrOnTheMainVoiceAtFullSteps() {
        assertNull(runtimeNotice(playing(null)))
        assertNull(runtimeNotice(playing(QUALITY)))
        assertNull(runtimeNotice(playing(null, reason = DowngradeReason.THERMAL)))
    }

    @Test
    fun theSafetyNetNamesItsCause() {
        assertEquals(RuntimeNotice.AUTO_HOT, runtimeNotice(playing(ECO, reason = DowngradeReason.THERMAL)))
        assertEquals(RuntimeNotice.AUTO_RUNWAY, runtimeNotice(playing(ECO, reason = DowngradeReason.RUNWAY)))
    }

    @Test
    fun aLightenedMainVoiceNamesItsCause() {
        assertEquals(RuntimeNotice.LOWERED_HOT, runtimeNotice(playing(QUALITY, degraded = true, reason = DowngradeReason.THERMAL)))
        assertEquals(RuntimeNotice.LOWERED, runtimeNotice(playing(QUALITY, degraded = true, reason = DowngradeReason.RUNWAY)))
        // The retired Save-battery cause, should an old governor state still report it, reads as smoothness.
        assertEquals(RuntimeNotice.LOWERED, runtimeNotice(playing(QUALITY, degraded = true, reason = DowngradeReason.POWER_SAVER)))
        assertEquals(RuntimeNotice.LOWERED, runtimeNotice(playing(QUALITY, degraded = true)))
    }

    /** The lighter voice with no safety-net cause: no main voice for this language (or a switch still loading). */
    @Test
    fun theLighterVoiceWithoutACauseIsThePlainNotice() {
        assertEquals(RuntimeNotice.OTHER_ENGINE, runtimeNotice(playing(ECO)))
        assertEquals(RuntimeNotice.OTHER_ENGINE, runtimeNotice(playing(ECO, reason = DowngradeReason.POWER_SAVER)))
    }

    @Test
    fun theDockPillShowsWhatIsHeardAndMarksTheSafetyNet() {
        assertEquals(EnginePill.MAIN, enginePill(QUALITY, degraded = false, reason = DowngradeReason.NONE))
        assertEquals(EnginePill.MAIN_LOWERED, enginePill(QUALITY, degraded = true, reason = DowngradeReason.THERMAL))
        assertEquals(EnginePill.LIGHTER, enginePill(ECO, degraded = false, reason = DowngradeReason.NONE))
        assertEquals(EnginePill.LIGHTER_AUTO, enginePill(ECO, degraded = false, reason = DowngradeReason.THERMAL))
        assertEquals(EnginePill.LIGHTER_AUTO, enginePill(ECO, degraded = false, reason = DowngradeReason.RUNWAY))
        assertEquals(EnginePill.LIGHTER, enginePill(ECO, degraded = false, reason = DowngradeReason.POWER_SAVER))
    }
}
