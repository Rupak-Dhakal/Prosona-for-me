package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.SynthesisParams
import app.dinle.data.GovernorMode
import app.dinle.playback.ResourceGovernor.Cause
import app.dinle.playback.ResourceGovernor.Level
import app.dinle.playback.ResourceGovernor.Signals
import app.dinle.playback.ResourceGovernor.Thermal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.launch

/** Governor v2 (docs/specs/governor-quality-stable.md §4.1, G1–G38). */
class ResourceGovernorTest {
    private var now = 0L
    private var headroom: Float? = null
    private val governor = ResourceGovernor(clock = { now }, headroom = { headroom }).also {
        it.onRunStart(EngineKind.QUALITY, Watermarks.forKind(EngineKind.QUALITY))
    }
    private val high = Watermarks.forKind(EngineKind.QUALITY).highMs

    private fun level(): Level = governor.evaluate()

    private fun signals(thermal: Thermal = Thermal.NONE, powerSave: Boolean = false, battery: Int = 100, charging: Boolean = false) =
        governor.onSignals(Signals(thermal, powerSave, battery, charging))

    private fun seg(synthMs: Long, audioMs: Long, gapMs: Long = 180, buffered: Long, steps: Int = 5, first: Boolean = false) =
        governor.onSegment(ResourceGovernor.Sample(EngineKind.QUALITY, steps, synthMs, audioMs + gapMs, buffered, first))

    /** One sample adding 4 s of buffer (3 820 ms audio + 180 ms gap) at effective RTF [r]. */
    private fun atRtf(r: Double, buffered: Long, steps: Int = 5) = seg((4_000 * r).toLong(), 3_820, buffered = buffered, steps = steps)

    /** Primes the run at low water, then one sample at R 1.3 with 10 s buffered (TTE 43 s): REDUCED (RUNWAY). */
    private fun startRunwayEpisode() {
        atRtf(1.3, buffered = 20_000)
        repeat(3) { atRtf(1.3, buffered = 10_000) }
        assertEquals(Level.REDUCED, level())
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    // ---- Thermal and power (G1–G20) ----

    @Test
    fun coolPhoneIsFullWithoutPacing() { // G1
        headroom = 0.4f
        signals()
        assertEquals(Level.FULL, level())
        assertFalse(governor.pacingActive())
    }

    @Test
    fun lightThermalPacesButKeepsFull() { // G2
        signals(Thermal.LIGHT)
        now += 10 * 60_000
        assertEquals(Level.FULL, level())
        assertTrue(governor.pacingActive())
    }

    @Test
    fun moderateThermalPacesButKeepsFull() { // G3 (default mode)
        signals(Thermal.MODERATE)
        now += 10 * 60_000
        assertEquals(Level.FULL, level())
        assertTrue(governor.pacingActive())
    }

    @Test
    fun headroomPacesButKeepsFull() { // G4
        headroom = 0.9f
        assertTrue(governor.pacingActive())
        now += 10 * 60_000
        assertEquals(Level.FULL, level())

        val cool = ResourceGovernor(clock = { now }, headroom = { 0.74f })
        assertFalse(cool.pacingActive())
    }

    @Test
    fun powerSaveAndLowBatteryChangeNothingByDefault() { // G5
        signals(powerSave = true, battery = 5)
        now += 10 * 60_000
        assertEquals(Level.FULL, level())
        assertFalse(governor.pacingActive())
    }

    @Test
    fun sustainedSevereGoesEcoAfterTheDwellByDefault() { // G6, v1.7.1: the automatic safety net
        signals(Thermal.SEVERE)
        now = ResourceGovernor.THERMAL_DWELL_MS - 1
        assertEquals(Level.FULL, level()) // heat alone never lowers the steps: FULL until the voice changes
        assertTrue(governor.pacingActive())
        now = ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())
        assertEquals(Cause.THERMAL, governor.cause())
    }

    @Test
    fun moderateStillDegradesThroughTheRunwayWhenThrottlingMakesRAboveOne() { // G6b
        signals(Thermal.MODERATE)
        now += ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.FULL, level())
        startRunwayEpisode() // R 1.3: the producer really fell behind
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    @Test
    fun aSevereBlipShorterThanTheDwellChangesNothing() { // G7
        signals(Thermal.SEVERE)
        now = 29_000
        assertEquals(Level.FULL, level())
        signals()
        repeat(60) {
            now += 10_000
            assertEquals(Level.FULL, level())
        }
    }

    @Test
    fun criticalGoesEcoAtOnce() { // G8, v1.7.1: no dwell; the platform is already shedding load
        signals(Thermal.SEVERE)
        now = 20_000
        assertEquals(Level.FULL, level())
        signals(Thermal.CRITICAL)
        assertEquals("no evaluate() needed", Level.ECO, governor.level.value)
        assertEquals(Cause.THERMAL, governor.cause())

        val cold = ResourceGovernor(clock = { now })
        cold.onSignals(Signals(thermal = Thermal.CRITICAL))
        assertEquals(Level.ECO, cold.level.value)
    }

    @Test
    fun headroomAboveOneCountsAsSevere() { // G9: the forecast alone, held for the dwell, steps down too
        headroom = 1.05f
        assertEquals(Level.FULL, level())
        now = 30_000
        assertEquals(Level.ECO, level())
        assertEquals(Cause.THERMAL, governor.cause())
    }

    @Test
    fun timeBasedTransitionsAdvanceOnEvaluateAlone() { // G10
        signals(Thermal.SEVERE) // the only onSignals: the dwell completes on evaluate()
        now = 30_000
        assertEquals(Level.ECO, governor.evaluate())
    }

    @Test
    fun adaptivePowerSaveIsMinimalAtOnce() { // G11
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level())
        assertEquals(Cause.POWER, governor.cause())
    }

    @Test
    fun adaptiveLowBatteryIsMinimalUnlessCharging() { // G12
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(battery = 19)
        assertEquals(Level.MINIMAL, level())

        val charging = ResourceGovernor(clock = { now }).also { it.setMode(GovernorMode.ADAPTIVE) }
        charging.onSignals(Signals(batteryPercent = 19, charging = true))
        assertEquals(Level.FULL, charging.evaluate())
    }

    @Test
    fun adaptiveModerateReducesAfterTheDwell() { // G13
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(Thermal.MODERATE)
        now = 29_999
        assertEquals(Level.FULL, level())
        now = 30_000
        assertEquals(Level.REDUCED, level())
        assertEquals(Cause.THERMAL, governor.cause())
    }

    @Test
    fun adaptiveSevereGoesEcoAfterTheDwell() { // G14
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(Thermal.SEVERE)
        now = 29_999
        assertEquals(Level.FULL, level())
        now = 30_000
        assertEquals(Level.ECO, level())
    }

    @Test
    fun turningAdaptiveOffRestoresAtOnce() { // G15
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level())
        governor.setMode(GovernorMode.PREFER_QUALITY)
        assertEquals(Level.FULL, governor.level.value)
        assertNull(governor.cause())
    }

    @Test
    fun turningAdaptiveOffDoesNotEndARunwayEpisode() { // G16
        governor.setMode(GovernorMode.ADAPTIVE)
        startRunwayEpisode()
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level()) // POWER on top of the runway episode
        governor.setMode(GovernorMode.PREFER_QUALITY)
        assertEquals(Level.MINIMAL, governor.level.value)
    }

    @Test
    fun nanHeadroomIsIgnored() { // G17
        headroom = Float.NaN
        assertEquals(Level.FULL, level())
        assertFalse(governor.pacingActive())
        now = 60_000
        headroom = 0f // unsupported
        assertFalse(governor.pacingActive())
    }

    @Test
    fun headroomIsPolledAtMostEvery10Seconds() { // G18
        var polls = 0
        val g = ResourceGovernor(clock = { now }, headroom = { polls++; 0.1f })
        g.evaluate()
        now += 5_000
        g.evaluate()
        assertEquals(1, polls)
        now += 5_000
        g.evaluate()
        assertEquals(2, polls)
    }

    @Test
    fun pacingStaysOnUntil60sOfCool() { // G19
        signals(Thermal.LIGHT)
        assertTrue(governor.pacingActive())
        signals()
        now = ResourceGovernor.PACE_EXIT_MS - 1
        assertTrue(governor.pacingActive())
        now = ResourceGovernor.PACE_EXIT_MS
        assertFalse(governor.pacingActive())
    }

    @Test
    fun aWarmBlipRestartsTheCoolClock() { // G20
        signals(Thermal.LIGHT)
        signals()
        now = 50_000
        signals(Thermal.LIGHT)
        signals()
        now = 50_000 + ResourceGovernor.PACE_EXIT_MS - 1
        assertTrue(governor.pacingActive())
        now = 50_000 + ResourceGovernor.PACE_EXIT_MS
        assertFalse(governor.pacingActive())
    }

    @Test
    fun pacingIsSuspendedDuringARunwayEpisodeAndResumesAfter() { // G21
        signals(Thermal.LIGHT)
        assertTrue(governor.pacingActive())
        startRunwayEpisode()
        assertFalse(governor.pacingActive())
        atRtf(0.5, buffered = high, steps = 4) // refilled
        now += ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
        assertTrue(governor.pacingActive())
    }

    // ---- The runway rule (G22–G33) ----

    @Test
    fun burstStartsBelowLowWaterAreNotRisk() { // G22: R1 regression
        for (r in listOf(0.65, 0.95)) {
            var buffered = 18_000L
            repeat(1_000) { i ->
                atRtf(r, buffered = buffered)
                now += (4_000 * r).toLong()
                // Burst-then-idle: fill to 60 s, drain to 18 s, fill again; every burst starts below low water.
                buffered = if (buffered >= 60_000) 18_000 else buffered + 4_000 - (4_000 * r).toLong()
                assertEquals("R $r sample $i", Level.FULL, level())
            }
        }
    }

    @Test
    fun coolProseStaysFullForAnHour() { // G23
        headroom = 0.4f
        signals(battery = 80)
        var buffered = 0L
        var i = 0
        while (now < 3_600_000) {
            val audio = if (i % 7 == 0) 700L else 4_000L
            seg((audio * 0.35).toLong(), audio, buffered = buffered, first = i == 0)
            buffered = if (buffered >= 60_000) 19_000 else buffered + audio
            now += audio
            assertEquals("segment $i", Level.FULL, level())
            i++
        }
    }

    @Test
    fun hamletCuesNeverDegrade() { // G24
        fun play(gapMs: Long, restartEvery: Int?) {
            governor.onRunStart(EngineKind.QUALITY, Watermarks.forKind(EngineKind.QUALITY))
            var buffered = 0L
            repeat(1_000) { i ->
                if (restartEvery != null && i % restartEvery == 0) {
                    governor.onRunStart(EngineKind.QUALITY, Watermarks.forKind(EngineKind.QUALITY))
                    buffered = 0
                }
                buffered += 500 + gapMs
                seg(480, 500, gapMs = gapMs, buffered = buffered)
                if (buffered >= 60_000) buffered = 20_000
                now += 480
                assertEquals("gap $gapMs cue $i", Level.FULL, level())
            }
        }
        play(gapMs = 450, restartEvery = null)
        play(gapMs = 225, restartEvery = null) // pause scale 0.5
        play(gapMs = 450, restartEvery = 20)
    }

    @Test
    fun initialFillIsNeverRisk() { // G25: R 1.5, Σ synth 18 s, under the 6 s floor
        repeat(3) { atRtf(1.5, buffered = 3_000) }
        assertEquals(1.5, governor.effectiveRtf()!!, 1e-9)
        assertEquals(Level.FULL, level())
    }

    @Test
    fun aStarvedProducerIsCaughtWithoutReachingLowWater() { // G26
        seg(5_200, 3_820, buffered = 10_000, first = true)
        repeat(2) {
            atRtf(1.3, buffered = 10_000)
            assertEquals(Level.FULL, level())
        }
        atRtf(1.3, buffered = 10_000) // Σ synth 20.8 s: primed
        assertEquals(Level.REDUCED, level())
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    @Test
    fun slowProducerDegradesBeforeTheBufferEmpties() { // G27
        atRtf(1.25, buffered = 20_000) // primed at low water
        var buffered = 40_000L
        while (buffered >= 18_000) {
            atRtf(1.25, buffered = buffered)
            assertEquals("buffered $buffered", Level.FULL, level())
            buffered -= 1_000
        }
        atRtf(1.25, buffered = 17_999)
        assertEquals(Level.REDUCED, level())
    }

    @Test
    fun aStallBelowTheFloorDegrades() { // G28
        atRtf(0.5, buffered = 20_000)
        atRtf(0.5, buffered = RunwayMonitor.FLOOR_MS - 1)
        assertEquals(Level.REDUCED, level())
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    @Test
    fun fourStepsThatKeepUpHold() { // G29
        startRunwayEpisode()
        repeat(100) {
            atRtf(0.8, buffered = 30_000, steps = 4)
            now += 3_200
            assertEquals(Level.REDUCED, level())
        }
    }

    @Test
    fun stillAtRiskAtFourStepsGoesMinimalOnTheThirdSample() { // G30
        startRunwayEpisode()
        repeat(2) {
            atRtf(1.3, buffered = 10_000, steps = 4)
            assertEquals(Level.REDUCED, level())
        }
        atRtf(1.3, buffered = 10_000, steps = 4)
        assertEquals(Level.MINIMAL, level())
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    @Test
    fun stillAtRiskAtThreeStepsGoesEco() { // G31
        startRunwayEpisode()
        repeat(3) { atRtf(1.3, buffered = 10_000, steps = 4) }
        assertEquals(Level.MINIMAL, level())
        repeat(2) {
            atRtf(1.3, buffered = 10_000, steps = 3)
            assertEquals(Level.MINIMAL, level())
        }
        atRtf(1.3, buffered = 10_000, steps = 3)
        assertEquals(Level.ECO, level())
        assertEquals(Cause.RUNWAY, governor.cause())
    }

    @Test
    fun aLateFiveStepSampleDoesNotCountTowardEscalation() { // G32
        startRunwayEpisode()
        repeat(3) { atRtf(1.3, buffered = 10_000, steps = 5) } // made before the level applied
        assertEquals(Level.REDUCED, level())
        repeat(2) { atRtf(1.3, buffered = 10_000, steps = 4) }
        assertEquals(Level.REDUCED, level())
        atRtf(1.3, buffered = 10_000, steps = 4)
        assertEquals(Level.MINIMAL, level())
    }

    @Test
    fun runwayRecoveryNeedsARefill() { // G33
        startRunwayEpisode()
        var buffered = 20_000L
        repeat(10 * 60 / 2) { // 10 min at R 0.7, never above 50 s
            atRtf(0.7, buffered = buffered, steps = 4)
            buffered = if (buffered >= 50_000) 20_000 else buffered + 1_200
            now += 2_000
            assertEquals(Level.REDUCED, level())
        }
        atRtf(0.7, buffered = 55_000, steps = 4) // ≥ 0.9 × 60 s
        now += ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
        assertNull(governor.cause())
    }

    // ---- Recovery, back-off and levels (G34–G38) ----

    @Test
    fun recoveryStepsOneLevelAtATime() { // G34
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level())
        signals()
        now = ResourceGovernor.RECOVERY_MS - 1
        assertEquals(Level.MINIMAL, level())
        now = ResourceGovernor.RECOVERY_MS
        assertEquals(Level.REDUCED, level())
        now = 2 * ResourceGovernor.RECOVERY_MS - 1
        assertEquals(Level.REDUCED, level())
        now = 2 * ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
    }

    @Test
    fun relapsesDoubleTheRecoveryUpToTheCapAndQuietResetsIt() { // G35
        governor.setMode(GovernorMode.ADAPTIVE)

        /** A power-save episode from FULL; returns how long the first step down took. */
        fun episode(): Long {
            signals(powerSave = true)
            assertEquals(Level.MINIMAL, level())
            signals()
            val start = now
            while (level() == Level.MINIMAL) now += 1_000
            val took = now - start
            while (level() != Level.FULL) now += 1_000
            return took
        }
        assertEquals(120_000L, episode())
        assertEquals(240_000L, episode())
        assertEquals(480_000L, episode())
        assertEquals(960_000L, episode())
        assertEquals(960_000L, episode())
        now += ResourceGovernor.RELAPSE_WINDOW_MS
        assertEquals(Level.FULL, level())
        assertEquals(120_000L, episode())
    }

    @Test
    fun ecoSamplesResetTheRunway() { // G36
        atRtf(1.1, buffered = 20_000)
        repeat(3) { atRtf(1.1, buffered = 30_000) }
        assertEquals(1.1, governor.effectiveRtf()!!, 1e-9)
        governor.onSegment(ResourceGovernor.Sample(EngineKind.ECO, 5, 400, 4_000, 0, firstOfRun = false))
        assertNull(governor.effectiveRtf())
        assertEquals(Level.FULL, level())
    }

    @Test
    fun worseLevelsApplyAtOnceAndCanSkipLevels() { // G37
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level()) // FULL → MINIMAL in one step
        signals(Thermal.SEVERE, powerSave = true)
        now = ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())

        val cold = ResourceGovernor(clock = { now })
        val t0 = now
        cold.onSignals(Signals(thermal = Thermal.CRITICAL))
        now = t0 + ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, cold.evaluate()) // FULL → ECO in one step
    }

    // ---- v1.7.1: the automatic safety net's cool-down (hysteresis, one step back, relapse back-off) ----

    /** SEVERE held past the dwell: ECO for THERMAL. */
    private fun heatEpisode() {
        signals(Thermal.SEVERE)
        now += ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())
        assertEquals(Cause.THERMAL, governor.cause())
    }

    @Test
    fun aWarmButNoLongerSeverePhoneKeepsTheLighterVoice() { // hysteresis: in at SEVERE, out only at LIGHT or cooler
        heatEpisode()
        signals(Thermal.MODERATE)
        repeat(60) {
            now += 10_000
            assertEquals(Level.ECO, level())
        }
        assertTrue(governor.blocksQuality())
        assertEquals(Cause.THERMAL, governor.cause())
    }

    @Test
    fun aForecastStillAboveSevereKeepsTheLighterVoice() {
        heatEpisode()
        headroom = 1.05f // the status dropped, the forecast did not
        signals(Thermal.LIGHT)
        repeat(30) {
            now += 10_000
            assertEquals(Level.ECO, level())
        }
    }

    @Test
    fun coolingBelowTheThresholdReturnsToFullInOneStepAfterTheRecoveryPeriod() {
        heatEpisode()
        signals(Thermal.LIGHT) // cool enough: the recovery clock starts
        val cooledAt = now
        now = cooledAt + ResourceGovernor.RECOVERY_MS - 1
        assertEquals(Level.ECO, level())
        now = cooledAt + ResourceGovernor.RECOVERY_MS
        // Heat never lowered the steps, so there is no MINIMAL or REDUCED rung on the way back.
        assertEquals(Level.FULL, level())
        assertNull(governor.cause())
        assertFalse(governor.blocksQuality())
    }

    @Test
    fun warmingAgainDuringTheCoolDownRestartsIt() {
        heatEpisode()
        signals(Thermal.NONE)
        now += ResourceGovernor.RECOVERY_MS - 1_000
        signals(Thermal.MODERATE) // not severe, but not cool either: the clock stops
        now += 60_000
        assertEquals(Level.ECO, level())
        signals(Thermal.NONE)
        val cooledAt = now
        now = cooledAt + ResourceGovernor.RECOVERY_MS - 1
        assertEquals(Level.ECO, level())
        now = cooledAt + ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
    }

    @Test
    fun aRelapseSoonAfterRecoveringDoublesTheNextCoolDown() { // no rapid flapping between voices
        heatEpisode()
        signals(Thermal.NONE)
        now += ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
        heatEpisode() // within RELAPSE_WINDOW_MS
        signals(Thermal.NONE)
        val cooledAt = now
        now = cooledAt + 2 * ResourceGovernor.RECOVERY_MS - 1
        assertEquals(Level.ECO, level())
        now = cooledAt + 2 * ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
    }

    @Test
    fun aRunwayEpisodeStillStepsBackOneLevelAtATime() { // the one-step return is for heat only
        startRunwayEpisode()
        repeat(3) { atRtf(1.3, buffered = 10_000, steps = 4) }
        assertEquals(Level.MINIMAL, level())
        atRtf(0.5, buffered = high, steps = 3) // refilled
        now += ResourceGovernor.RECOVERY_MS
        assertEquals(Level.REDUCED, level())
        now += ResourceGovernor.RECOVERY_MS
        assertEquals(Level.FULL, level())
    }

    @Test
    fun paramsForAndIsDegraded() { // G38
        val p = SynthesisParams(BookLanguage.EN)
        assertEquals(p, ResourceGovernor.paramsFor(EngineKind.QUALITY, p, Level.FULL))
        assertEquals(4, ResourceGovernor.paramsFor(EngineKind.QUALITY, p, Level.REDUCED).numSteps)
        assertEquals(3, ResourceGovernor.paramsFor(EngineKind.QUALITY, p, Level.MINIMAL).numSteps)
        assertEquals(3, ResourceGovernor.paramsFor(EngineKind.QUALITY, p, Level.ECO).numSteps)
        Level.entries.forEach { assertEquals(p, ResourceGovernor.paramsFor(EngineKind.ECO, p, it)) }
        assertFalse(ResourceGovernor.isDegraded(EngineKind.QUALITY, Level.FULL))
        assertTrue(ResourceGovernor.isDegraded(EngineKind.QUALITY, Level.REDUCED))
        assertFalse(ResourceGovernor.isDegraded(EngineKind.ECO, Level.ECO))
        // Never more steps than asked for.
        assertEquals(2, ResourceGovernor.paramsFor(EngineKind.QUALITY, p.copy(numSteps = 2), Level.REDUCED).numSteps)
    }

    @Test
    fun describeUsesRootLocaleNumbers() {
        val saved = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
            headroom = 0.91f
            repeat(4) { atRtf(1.18, buffered = 14_200) }
            val d = governor.describe()
            assertTrue(d, d.contains("headroom=0.91") && d.contains("rtfEff=1.18") && d.contains("buf=14.2s"))
        } finally {
            java.util.Locale.setDefault(saved)
        }
    }

    // ---- Device fixes ----

    @Test
    fun savingBatteryTurnedOnWhileUnpluggedBelow20IsMinimalAtOnce() { // bug 2: the live toggle
        signals(battery = 15, charging = false)
        assertEquals(Level.FULL, level())
        governor.setMode(GovernorMode.ADAPTIVE)
        assertEquals("no evaluate() needed", Level.MINIMAL, governor.level.value)
        assertEquals(Cause.POWER, governor.cause())
    }

    @Test
    fun theCauseIsSetBeforeTheLevelIsPublished() = kotlinx.coroutines.runBlocking { // bug 2: "cause=null" log
        val seen = mutableListOf<Pair<Level, Cause?>>()
        // Unconfined runs the collector inside the assignment, like Main.immediate on the producer's thread.
        val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            governor.level.collect { seen += it to governor.cause() }
        }
        signals(Thermal.CRITICAL)
        now = ResourceGovernor.THERMAL_DWELL_MS
        level()
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(Thermal.CRITICAL, powerSave = true)
        job.cancel()
        assertEquals(listOf(Level.FULL to null, Level.ECO to Cause.THERMAL), seen)
    }

    @Test
    fun theUsersQualityChoiceStartsCleanAtFull() { // bug 1
        signals(Thermal.CRITICAL)
        now = ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())
        signals() // cooled; recovery would take 3 × 120 s
        governor.onUserChoseQuality()
        assertEquals(Level.FULL, governor.level.value)
        assertNull(governor.cause())
        assertEquals(Level.FULL, level())
    }

    @Test
    fun aStillSeverePhoneNeedsANewDwellAfterTheUsersChoice() { // bug 1
        signals(Thermal.SEVERE)
        now = ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())
        val chosenAt = now
        governor.onUserChoseQuality()
        now = chosenAt + ResourceGovernor.THERMAL_DWELL_MS - 1
        assertEquals(Level.FULL, level())
        now = chosenAt + ResourceGovernor.THERMAL_DWELL_MS
        assertEquals(Level.ECO, level())
    }

    @Test
    fun theUsersChoiceClearsTheRelapseBackOff() { // bug 1: "recovery=240s" stuck after a relapse
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        signals()
        while (level() != Level.FULL) now += 1_000
        signals(powerSave = true) // a relapse: recovery doubles to 240 s
        assertTrue(governor.describe(), governor.describe().contains("recovery=240s"))
        signals()
        governor.onUserChoseQuality()
        assertEquals(Level.FULL, governor.level.value)
        assertTrue(governor.describe(), governor.describe().contains("recovery=120s"))
    }

    // ---- Spec v3 A3: what a new session may start on after Auto-Eco ----

    @Test
    fun severeBlocksQualityOnlyOnceItHasHeldForTheDwell() {
        signals(Thermal.SEVERE)
        assertFalse(governor.blocksQuality())
        now += ResourceGovernor.THERMAL_DWELL_MS
        assertTrue(governor.blocksQuality())
        signals(Thermal.NONE)
        assertFalse("cooled: the next session may start on Quality", governor.blocksQuality())
    }

    @Test
    fun criticalBlocksQualityAtOnce() {
        signals(Thermal.CRITICAL)
        assertTrue(governor.blocksQuality())
    }

    @Test
    fun aRunwayEpisodeDoesNotBlockANewSession() { // it describes the run that starved, not the phone
        startRunwayEpisode()
        repeat(6) { atRtf(1.3, buffered = 10_000, steps = 4) }
        repeat(6) { atRtf(1.3, buffered = 10_000, steps = 3) }
        assertEquals(Level.ECO, level())
        assertEquals(Cause.RUNWAY, governor.cause())
        assertFalse(governor.blocksQuality())
    }

    @Test
    fun adaptiveSevereBlocksButPowerSavingAloneDoesNot() {
        governor.setMode(GovernorMode.ADAPTIVE)
        signals(powerSave = true)
        assertEquals(Level.MINIMAL, level())
        assertFalse(governor.blocksQuality()) // fewer steps, never Eco
        signals(Thermal.SEVERE)
        now += ResourceGovernor.THERMAL_DWELL_MS
        assertTrue(governor.blocksQuality())
    }

    @Test
    fun askingChangesNoLevel() {
        signals(Thermal.SEVERE)
        now += ResourceGovernor.THERMAL_DWELL_MS
        assertTrue(governor.blocksQuality())
        assertEquals(Level.FULL, governor.level.value) // only evaluate() moves the level
    }
}
