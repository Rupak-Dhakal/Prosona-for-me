package app.dinle.playback

import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.SynthesisParams
import app.dinle.data.GovernorMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * §3.5 (governor v2, docs/specs/governor-quality-stable.md): keeps Quality at full fidelity for as long as it is
 * physically safe. Pure logic (no android.*); [DeviceSignals] feeds it on a phone.
 *
 * Two independent outputs:
 * - **Pacing** ([pacingActive]): when the phone is merely warm, the producer duty-cycles instead of bursting. It is
 *   inaudible and never lowers quality.
 * - **[Level]**: lowers QUALITY's flow steps (5 → 4 → 3) and finally requests Auto-Eco when the buffer is really
 *   running dry ([RunwayMonitor]). v1.7.1, the automatic safety net: SEVERE held for [THERMAL_DWELL_MS], or CRITICAL
 *   at once, requests Auto-Eco (the lighter voice) for [Cause.THERMAL]. [GovernorMode.ADAPTIVE] is no longer offered
 *   in Settings (SettingsRepository reads every stored value as PREFER_QUALITY) and is kept only for its tests. No
 *   level ever changes the engine profile, so nothing reloads.
 *
 * Worse levels apply at once; better ones one at a time, each after [recoveryMs] (doubled on a relapse), and for a
 * runway episode only once the buffer has refilled. A heat episode has hysteresis: it starts at SEVERE but holds until
 * the phone is at most [RECOVERY_THERMAL], and then returns to FULL in one step (heat never lowered the steps). The
 * producer calls [evaluate] between segments and on its idle poll, so time-based transitions advance without new
 * segments. The governor never picks an engine.
 */
class ResourceGovernor(
    private val clock: () -> Long,
    /** `PowerManager.getThermalHeadroom(10)` on API 30+, else null. Polled at most every [HEADROOM_POLL_MS]. */
    private val headroom: () -> Float? = { null },
) {
    /** Ordered: each one is worse than the one before. */
    enum class Level { FULL, REDUCED, MINIMAL, ECO }

    /** PowerManager thermal status, folded to what the governor distinguishes (EMERGENCY/SHUTDOWN are CRITICAL). */
    enum class Thermal { NONE, LIGHT, MODERATE, SEVERE, CRITICAL }

    /** Why the level is above FULL. */
    enum class Cause { THERMAL, RUNWAY, POWER }

    data class Signals(
        val thermal: Thermal = Thermal.NONE,
        val powerSave: Boolean = false,
        val batteryPercent: Int = 100,
        val charging: Boolean = false,
    )

    /**
     * One synthesized segment: [synthMs] of synthesis that added [addedMs] of buffer (audio plus the sink's gap),
     * leaving [bufferedMs] queued after it was enqueued.
     */
    data class Sample(
        val kind: EngineKind,
        val numSteps: Int,
        val synthMs: Long,
        val addedMs: Long,
        val bufferedMs: Long,
        val firstOfRun: Boolean,
    )

    private val _level = MutableStateFlow(Level.FULL)

    /** The level the producer applies from its next segment (better levels wait for a block start). */
    val level: StateFlow<Level> = _level.asStateFlow()

    private var mode = GovernorMode.PREFER_QUALITY
    private var signals = Signals()
    private var lastHeadroom: Float? = null
    private var headroomPolledAt = Long.MIN_VALUE

    /** Since when the effective thermal status has been at least MODERATE / SEVERE / CRITICAL. */
    private val atLeastSince = mutableMapOf<Thermal, Long>()
    private val runway = RunwayMonitor()
    private var marks: Watermarks? = null
    private var cause: Cause? = null
    private var runwayEpisode = false
    private var refilled = false
    private var lowerSince: Long? = null
    private var recoveryMs = RECOVERY_MS
    private var lastRestoreAt: Long? = null
    private var pacing = false
    private var coolSince: Long? = null

    @Synchronized
    fun onSignals(value: Signals) {
        signals = value
        update()
    }

    /** The user's Settings choice. Turning ADAPTIVE off restores at once unless a runway episode is active. */
    @Synchronized
    fun setMode(value: GovernorMode) {
        mode = value
        val now = clock()
        refresh(now)
        val (target, _) = target()
        if (target < _level.value && !runwayEpisode) {
            lowerSince = null
            recoveryMs = RECOVERY_MS
            if (target == Level.FULL) cause = null
            publish(target)
        } else {
            transition(now)
        }
    }

    /**
     * The user chose Quality by hand (for example after Auto-Eco): start clean at FULL. Episode, recovery back-off
     * and dwell clocks are cleared, so a status that is still high must hold for a new [THERMAL_DWELL_MS] before it
     * acts again. In ADAPTIVE a power cause (no dwell) applies again at the next evaluation, as the user opted in.
     */
    @Synchronized
    fun onUserChoseQuality() {
        val now = clock()
        cause = null
        runwayEpisode = false
        refilled = false
        lowerSince = null
        recoveryMs = RECOVERY_MS
        lastRestoreAt = null
        atLeastSince.clear()
        runway.startRun()
        refresh(now) // a status still held restarts its dwell from this moment
        publish(Level.FULL)
        transition(now)
    }

    /** A producer run starts: its initial fill is never counted as risk. */
    @Synchronized
    fun onRunStart(kind: EngineKind, marks: Watermarks) {
        this.marks = marks
        runway.startRun()
    }

    @Synchronized
    fun onSegment(sample: Sample) {
        if (sample.kind != EngineKind.QUALITY) {
            // ECO has nothing cheaper to fall back to; its timing must not keep a later Quality run degraded.
            runway.startRun()
        } else {
            val m = marks ?: Watermarks.forKind(sample.kind)
            runway.add(sample, m.lowMs)
            if (runwayEpisode && sample.bufferedMs >= RunwayMonitor.REFILL_FRACTION * m.highMs) refilled = true
        }
        update()
    }

    /** Re-reads the time-based parts (headroom, dwell, recovery, pacing exit) and returns the level for the next segment. */
    @Synchronized
    fun evaluate(): Level {
        update()
        return _level.value
    }

    /** Whether the producer should duty-cycle now: the phone is warm and no runway episode needs a fast refill. */
    @Synchronized
    fun pacingActive(): Boolean {
        update()
        return pacing && !runwayEpisode
    }

    @Synchronized
    fun cause(): Cause? = cause

    /**
     * Spec v3 A3: whether heat asks for Eco right now (its dwell held), for a new session after Auto-Eco. A runway
     * episode does not count: it describes the run that starved, and a new session starts from an empty buffer.
     * Power never asks for more than [Level.MINIMAL]. Reads the clocks; the level itself only moves in [evaluate].
     */
    @Synchronized
    fun blocksQuality(): Boolean {
        refresh(clock())
        return thermalLevel() == Level.ECO
    }

    @Synchronized
    fun effectiveRtf(): Double? = runway.effectiveRtf()

    /** One line for logcat (tag DinleGovernor); numbers use Locale.ROOT. */
    @Synchronized
    fun describe(): String {
        val tte = runway.timeToEmptyMs()
        return "mode=$mode level=${_level.value} cause=$cause thermal=${effectiveThermal()} " +
            "headroom=${lastHeadroom?.let { fmt("%.2f", it) }} pacing=${pacing && !runwayEpisode} " +
            "rtfEff=${runway.effectiveRtf()?.let { fmt("%.2f", it) }} n=${runway.samples()} steps=${runway.steps()} " +
            "buf=${fmt("%.1f", runway.lastBufferedMs() / 1000.0)}s tte=${tte?.let { "${it / 1000}s" }} " +
            "primed=${runway.primed()} refilled=$refilled recovery=${recoveryMs / 1000}s"
    }

    private fun update() {
        val now = clock()
        refresh(now)
        transition(now)
    }

    /** Headroom poll, thermal dwell clocks, pacing state and the back-off reset. */
    private fun refresh(now: Long) {
        pollHeadroom(now)
        val thermal = effectiveThermal()
        for (t in DWELL_LEVELS) {
            if (thermal >= t) atLeastSince.putIfAbsent(t, now) else atLeastSince.remove(t)
        }
        val warm = signals.thermal >= Thermal.LIGHT || (lastHeadroom ?: 0f) >= PACE_ENTER_HEADROOM
        if (warm) {
            pacing = true
            coolSince = null
        } else if (pacing) {
            val since = coolSince ?: now.also { coolSince = it }
            if (now - since >= PACE_EXIT_MS) {
                pacing = false
                coolSince = null
            }
        }
        // Ten quiet minutes at FULL forget earlier relapses.
        val restoredAt = lastRestoreAt
        if (_level.value == Level.FULL && restoredAt != null && now - restoredAt >= RELAPSE_WINDOW_MS) recoveryMs = RECOVERY_MS
    }

    private fun transition(now: Long) {
        val (target, targetCause) = target()
        val current = _level.value
        when {
            target > current -> {
                val restoredAt = lastRestoreAt
                if (current == Level.FULL && restoredAt != null && now - restoredAt < RELAPSE_WINDOW_MS) {
                    recoveryMs = minOf(recoveryMs * 2, MAX_RECOVERY_MS)
                }
                cause = targetCause
                lowerSince = null
                if (targetCause == Cause.RUNWAY) {
                    runwayEpisode = true
                    refilled = false
                }
                publish(target)
            }
            target == current -> {
                lowerSince = null
                if (targetCause == Cause.RUNWAY && !runwayEpisode) {
                    runwayEpisode = true
                    refilled = false
                }
            }
            else -> {
                val since = lowerSince ?: now.also { lowerSince = it }
                if (now - since >= recoveryMs && (!runwayEpisode || refilled)) {
                    // v1.7.1: heat only ever asked for the lighter voice, never fewer steps, so a cooled heat episode
                    // goes straight back to FULL instead of replaying Quality at 3 and then 4 steps.
                    val heatOver = cause == Cause.THERMAL && mode == GovernorMode.PREFER_QUALITY && target == Level.FULL
                    val next = if (heatOver) Level.FULL else Level.entries[current.ordinal - 1]
                    // A further step needs its own recovery period.
                    lowerSince = if (target < next) now else null
                    if (next == Level.FULL) {
                        lastRestoreAt = now
                        runwayEpisode = false
                        cause = null
                    }
                    publish(next)
                }
            }
        }
    }

    /**
     * Sets the level last, after cause and episode state: a collector on the same thread (Main.immediate) can run
     * inside this assignment and read [cause] and [describe] for its log line, which must already be the new ones.
     */
    private fun publish(level: Level) {
        _level.value = level
    }

    private fun thermalLevel(): Level = when (mode) {
        // Listening tests: even 4 steps is audibly worse (hiss, grain, clipped abbreviations), so heat never lowers the
        // steps: it asks for the lighter voice instead. LIGHT and MODERATE only pace; the runway rule still acts if
        // throttling makes R > 1.
        GovernorMode.PREFER_QUALITY -> {
            val thermal = effectiveThermal()
            when {
                // The platform is already shedding load: a dwell would only add heat.
                thermal >= Thermal.CRITICAL -> Level.ECO
                sustained(Thermal.SEVERE) -> Level.ECO
                // Hysteresis: once heat moved playback to the lighter voice, a merely warm phone keeps it.
                heatHold() && thermal > RECOVERY_THERMAL -> Level.ECO
                else -> Level.FULL
            }
        }
        GovernorMode.ADAPTIVE -> when {
            sustained(Thermal.SEVERE) -> Level.ECO
            sustained(Thermal.MODERATE) -> Level.REDUCED
            else -> Level.FULL
        }
    }

    private fun target(): Pair<Level, Cause?> {
        val thermalLevel = thermalLevel()
        val s = signals
        val powerLevel = if (mode == GovernorMode.ADAPTIVE && (s.powerSave || (s.batteryPercent < LOW_BATTERY_PERCENT && !s.charging))) {
            Level.MINIMAL
        } else {
            Level.FULL
        }
        val runwayLevel = if (!runway.atRisk()) {
            Level.FULL
        } else {
            when (_level.value) {
                Level.FULL -> Level.REDUCED
                Level.REDUCED -> if (escalates(REDUCED_STEPS)) Level.MINIMAL else Level.REDUCED
                Level.MINIMAL -> if (escalates(MINIMAL_STEPS)) Level.ECO else Level.MINIMAL
                Level.ECO -> Level.ECO
            }
        }
        val other = maxOf(thermalLevel, powerLevel)
        val otherCause = when {
            other == Level.FULL -> null
            thermalLevel >= powerLevel -> Cause.THERMAL
            else -> Cause.POWER
        }
        // RUNWAY wins ties: it has the stricter recovery.
        return if (runwayLevel > Level.FULL && runwayLevel >= other) runwayLevel to Cause.RUNWAY else other to otherCause
    }

    /** A heat episode holds the lighter voice; a runway or power episode at ECO is not heat and does not hold. */
    private fun heatHold(): Boolean = _level.value == Level.ECO && cause == Cause.THERMAL

    /** Still at risk after [ESCALATE_SAMPLES] samples made at [steps]: the current notch did not help. */
    private fun escalates(steps: Int): Boolean = runway.steps() == steps && runway.samples() >= ESCALATE_SAMPLES

    private fun sustained(t: Thermal): Boolean = atLeastSince[t]?.let { clock() - it >= THERMAL_DWELL_MS } == true

    /** The reported status, raised to SEVERE when the forecast says so (devices that never report a status). */
    private fun effectiveThermal(): Thermal =
        if ((lastHeadroom ?: 0f) >= SEVERE_HEADROOM) maxOf(signals.thermal, Thermal.SEVERE) else signals.thermal

    private fun pollHeadroom(now: Long) {
        if (headroomPolledAt != Long.MIN_VALUE && now - headroomPolledAt < HEADROOM_POLL_MS) return
        headroomPolledAt = now
        // The platform returns NaN when polled too often or when it has no forecast; 0 means unsupported.
        lastHeadroom = headroom()?.takeUnless { it.isNaN() || it <= 0f }
    }

    private fun fmt(pattern: String, value: Number): String = String.format(Locale.ROOT, pattern, value)

    companion object {
        /** Flow steps at REDUCED / at MINIMAL and ECO (Appendix A: −17…27 % / −34…41 % synthesis time). */
        const val REDUCED_STEPS: Int = 4
        const val MINIMAL_STEPS: Int = 3

        /** Filters status and forecast blips; skin temperature moves over minutes. */
        const val THERMAL_DWELL_MS: Long = 30_000

        /** v1.7.1: a heat episode ends only once the phone is at most this warm (it starts at SEVERE). */
        val RECOVERY_THERMAL: Thermal = Thermal.LIGHT
        const val RECOVERY_MS: Long = 120_000
        const val MAX_RECOVERY_MS: Long = 960_000

        /** An episode within this long of a return to FULL is a relapse and doubles the recovery time. */
        const val RELAPSE_WINDOW_MS: Long = 600_000
        const val HEADROOM_POLL_MS: Long = 10_000

        /** Below ADPF's "≈ LIGHT" 0.85: pacing is free, so it starts early. */
        const val PACE_ENTER_HEADROOM: Float = 0.75f

        /** ADPF: a forecast above 1.0 may be SEVERE or worse. */
        const val SEVERE_HEADROOM: Float = 1.0f
        const val PACE_EXIT_MS: Long = 60_000
        const val LOW_BATTERY_PERCENT: Int = 20

        /** Samples at the current step count before the next notch. */
        const val ESCALATE_SAMPLES: Int = 3

        private val DWELL_LEVELS = listOf(Thermal.MODERATE, Thermal.SEVERE, Thermal.CRITICAL)

        /** QUALITY above FULL runs at fewer flow steps; ECO has no lighter setting. */
        fun isDegraded(kind: EngineKind, level: Level): Boolean = kind == EngineKind.QUALITY && level != Level.FULL

        /** Only `numSteps` (per call) changes: there is deliberately no profileFor, so a level never reloads. */
        fun paramsFor(kind: EngineKind, params: SynthesisParams, level: Level): SynthesisParams =
            if (!isDegraded(kind, level)) {
                params
            } else {
                params.copy(numSteps = minOf(params.numSteps, if (level == Level.REDUCED) REDUCED_STEPS else MINIMAL_STEPS))
            }
    }
}
