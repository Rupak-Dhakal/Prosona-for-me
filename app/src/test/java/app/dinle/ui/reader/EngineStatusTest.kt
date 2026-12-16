package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineKind.ECO
import app.dinle.core.tts.EngineKind.QUALITY
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A4: the preferred engine (Settings) beside what really plays (PlaybackEngine.runtimeState); nothing is saved. */
class EngineStatusTest {

    private fun playing(
        engine: EngineKind?,
        degraded: Boolean = false,
        reason: DowngradeReason = DowngradeReason.NONE,
    ) = EffectivePlaybackState(effectiveEngine = engine, degraded = degraded, downgradeReason = reason)

    @Test
    fun noNoticeBeforeTheFirstPlayOrWhilePreferenceAndPlaybackAgree() {
        assertNull(runtimeNotice(QUALITY, playing(null)))
        assertNull(runtimeNotice(ECO, playing(null)))
        assertNull(runtimeNotice(QUALITY, playing(QUALITY)))
        assertNull(runtimeNotice(ECO, playing(ECO)))
    }

    /** Auto-Eco: Standard stays selected (the preference), and the notice says why Power Saver reads for now. */
    @Test
    fun autoEcoNamesItsCause() {
        assertEquals(RuntimeNotice.AUTO_HOT, runtimeNotice(QUALITY, playing(ECO, reason = DowngradeReason.THERMAL)))
        assertEquals(RuntimeNotice.AUTO_RUNWAY, runtimeNotice(QUALITY, playing(ECO, reason = DowngradeReason.RUNWAY)))
        assertTrue(RuntimeNotice.AUTO_HOT.offersStandard)
        assertTrue(RuntimeNotice.AUTO_RUNWAY.offersStandard)
    }

    @Test
    fun aLoweredStandardNamesItsCause() {
        assertEquals(RuntimeNotice.LOWERED_HOT, runtimeNotice(QUALITY, playing(QUALITY, degraded = true, reason = DowngradeReason.THERMAL)))
        assertEquals(RuntimeNotice.LOWERED_BATTERY, runtimeNotice(QUALITY, playing(QUALITY, degraded = true, reason = DowngradeReason.POWER_SAVER)))
        assertEquals(RuntimeNotice.LOWERED, runtimeNotice(QUALITY, playing(QUALITY, degraded = true, reason = DowngradeReason.RUNWAY)))
        assertEquals(RuntimeNotice.LOWERED, runtimeNotice(QUALITY, playing(QUALITY, degraded = true)))
    }

    /** Any other mismatch (a switch still loading, say) gets the plain notice: the choice itself is unchanged. */
    @Test
    fun anyOtherMismatchIsThePlainNotice() {
        assertEquals(RuntimeNotice.OTHER_ENGINE, runtimeNotice(QUALITY, playing(ECO)))
        assertEquals(RuntimeNotice.OTHER_ENGINE, runtimeNotice(ECO, playing(QUALITY)))
        RuntimeNotice.entries.filter { it.name.startsWith("AUTO") }.forEach { assertTrue(it.offersStandard) }
        RuntimeNotice.entries.filterNot { it.name.startsWith("AUTO") }.forEach { assertEquals(it.name, false, it.offersStandard) }
    }

    @Test
    fun theDockPillShowsWhatIsHeardAndMarksAutoEco() {
        assertEquals(EnginePill.STANDARD, enginePill(QUALITY, degraded = false, reason = DowngradeReason.NONE))
        assertEquals(EnginePill.STANDARD_LOWERED, enginePill(QUALITY, degraded = true, reason = DowngradeReason.THERMAL))
        assertEquals(EnginePill.POWER_SAVER, enginePill(ECO, degraded = false, reason = DowngradeReason.NONE))
        assertEquals(EnginePill.POWER_SAVER_AUTO, enginePill(ECO, degraded = false, reason = DowngradeReason.THERMAL))
        assertEquals(EnginePill.POWER_SAVER_AUTO, enginePill(ECO, degraded = false, reason = DowngradeReason.RUNWAY))
        // A power-saving downgrade only ever lowers Standard; on Power Saver it is the user's own choice.
        assertEquals(EnginePill.POWER_SAVER, enginePill(ECO, degraded = false, reason = DowngradeReason.POWER_SAVER))
    }
}
