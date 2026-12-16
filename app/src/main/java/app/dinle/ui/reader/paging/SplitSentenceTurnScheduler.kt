package app.dinle.ui.reader.paging

import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.PlaybackStatus
import kotlin.math.roundToLong

/** Turn to [pageIndex] once [atAudibleMs] of the current sentence has been heard (spec §13.1). */
data class PageTurn(val pageIndex: Int, val atAudibleMs: Long)

/**
 * A sentence that ran uninterrupted into its successor, usable to calibrate the reading rate. [userSpeed], [preset]
 * and [pauseScale] are the ones it was heard with, which the settings may have left by the time it is reported.
 */
data class CompletedSentence(
    val ref: SegmentRef,
    val audibleMs: Long,
    val userSpeed: Float,
    val preset: ProsodyPreset,
    val pauseScale: Float,
) {
    /** The tempo the engine spoke it at (spec v3 §5.5): what the reading rate is measured against. */
    val speed: Float get() = ProsodyPlanner.calibrateTempo(userSpeed, preset)
}

/**
 * Audible milliseconds spent in the current sentence (spec §13.1).
 *
 * The frozen playback contract reports only which sentence is audible, never its progress, so the reader measures
 * time itself. Only `PLAYING` counts as audible. `nowMs` is a monotonic clock supplied by the caller, which keeps
 * this class pure and testable.
 */
class SentenceClock {
    private var ref: SegmentRef? = null
    private var speed: Float = Float.NaN
    private var preset: ProsodyPreset = ProsodyPreset.DEFAULT
    private var pauseScale: Float = Float.NaN
    private var status: PlaybackStatus = PlaybackStatus.IDLE
    private var lastTickMs: Long = 0L
    private var accruedMs: Long = 0L

    // False once the sentence was paused, restarted or re-timed: its measured time no longer reflects the rate.
    private var clean: Boolean = false

    /**
     * Feed every observed state with the user's [speed] and the [preset] and [pauseScale] playback plans with; returns
     * a [CompletedSentence] when the previous sentence finished cleanly (for calibration), else null.
     */
    fun onState(
        status: PlaybackStatus,
        current: SegmentRef?,
        speed: Float,
        preset: ProsodyPreset,
        pauseScale: Float,
        nowMs: Long,
    ): CompletedSentence? {
        // Time since the last observation belongs to the sentence that was audible then.
        if (this.status == PlaybackStatus.PLAYING) accruedMs += (nowMs - lastTickMs).coerceAtLeast(0L)
        var completed: CompletedSentence? = null
        val previous = ref
        when {
            current != previous -> {
                if (previous != null && clean && current != null && current.followsDirectly(previous)) {
                    // Its own prosody, even when this same emission already carries new settings.
                    completed = CompletedSentence(previous, accruedMs, this.speed, this.preset, this.pauseScale)
                }
                ref = current
                accruedMs = 0L
                clean = current != null
                this.speed = speed
                this.preset = preset
                this.pauseScale = pauseScale
            }
            speed != this.speed || preset != this.preset || pauseScale != this.pauseScale -> {
                // A speed or prosody change goes through restartAt: the sentence is re-synthesized from its start.
                accruedMs = 0L
                clean = false
                this.speed = speed
                this.preset = preset
                this.pauseScale = pauseScale
            }
            (this.status == PlaybackStatus.PLAYING || this.status == PlaybackStatus.PAUSED) &&
                (status == PlaybackStatus.BUFFERING || status == PlaybackStatus.PREPARING) -> {
                // A restart in place (voice, cast or engine; the sink dropped while paused) replays the sentence from
                // its beginning. An underrun looks the same from here and is treated the same: never a clean sample.
                accruedMs = 0L
                clean = false
            }
        }
        if (status.interrupts()) clean = false
        this.status = status
        lastTickMs = nowMs
        return completed
    }

    /** Audible ms in the current sentence at [nowMs], including the running `PLAYING` stretch. */
    fun elapsedMs(nowMs: Long): Long {
        val running = if (status == PlaybackStatus.PLAYING) (nowMs - lastTickMs).coerceAtLeast(0L) else 0L
        return accruedMs + running
    }

    private fun SegmentRef.followsDirectly(prev: SegmentRef): Boolean =
        chapterIndex == prev.chapterIndex && segmentIndex == prev.segmentIndex + 1

    // IDLE and ERROR stop playback outright; like a pause, the sentence's measured time is no longer a full read.
    private fun PlaybackStatus.interrupts(): Boolean =
        this == PlaybackStatus.PAUSED || this == PlaybackStatus.IDLE || this == PlaybackStatus.ERROR
}

/**
 * Estimates when a sentence split across pages crosses each page boundary (spec §13.1), so a HORIZONTAL reader turns
 * the page while the voice is still inside the sentence instead of waiting for the next one.
 *
 * The estimate is linear in characters: a characters-per-second rate at 1× speed, starting at [defaultCps] and
 * calibrated from cleanly completed sentences, kept within [minCps]..[maxCps] so one odd sentence cannot derail it.
 */
class SplitSentenceTurnScheduler(
    defaultCps: Float = 15f,
    private val minCps: Float = 6f,
    private val maxCps: Float = 40f,
) {
    private var cps1x: Float = defaultCps.coerceIn(minCps, maxCps)

    /** The calibrated 1× rate scaled by [speed], the engine's tempo, which is clamped to the player's 0.5..2 range. */
    fun charsPerSecond(speed: Float): Float = cps1x * clampSpeed(speed)

    /**
     * Folds a completed sentence into the rate. [audibleMs] runs to the start of the next sentence, so it includes the
     * sentence's planned [trailingPauseMs] (spec v3: up to 1,050 ms at a section break); only the rest is speech, and
     * only speech measures the reading rate. The pause is clamped to the measured time. Sentences under [MIN_CHARS]
     * characters or with under [MIN_MS] ms of speech are ignored: their time is dominated by fixed pauses.
     */
    fun recordSentence(chars: Int, audibleMs: Long, speed: Float, trailingPauseMs: Long = 0L) {
        val speechMs = audibleMs - trailingPauseMs.coerceIn(0L, audibleMs.coerceAtLeast(0L))
        if (chars < MIN_CHARS || speechMs < MIN_MS) return
        val sample = chars / (speechMs / 1000f) / clampSpeed(speed)
        cps1x = (cps1x + ALPHA * (sample - cps1x)).coerceIn(minCps, maxCps)
    }

    /**
     * Every turn inside the sentence `[segStart, segEnd)`, in increasing order: one per page boundary strictly inside
     * the sentence, to the page that starts at that boundary.
     */
    fun turnsFor(slices: List<PageSlice>, segStart: Int, segEnd: Int, speed: Float): List<PageTurn> {
        if (slices.isEmpty() || segEnd <= segStart) return emptyList()
        val length = (segEnd - segStart).toDouble()
        val durationMs = length * 1000.0 / charsPerSecond(speed)
        val turns = ArrayList<PageTurn>()
        slices.forEachIndexed { index, slice ->
            val b = slice.startCharOffset
            if (b in (segStart + 1) until segEnd) {
                // Linear in characters: the voice crosses the boundary at the same fraction of the sentence's time.
                val ratio = (b - segStart) / length
                turns += PageTurn(index, (ratio * durationMs).roundToLong())
            }
        }
        return turns
    }

    /** The first turn to a page after [currentPage], or null; pages already shown need no turn. */
    fun nextTurn(slices: List<PageSlice>, segStart: Int, segEnd: Int, speed: Float, currentPage: Int): PageTurn? =
        turnsFor(slices, segStart, segEnd, speed).firstOrNull { it.pageIndex > currentPage }

    private fun clampSpeed(speed: Float): Float = if (speed.isNaN()) 1f else speed.coerceIn(MIN_SPEED, MAX_SPEED)

    private companion object {
        const val MIN_CHARS: Int = 20
        const val MIN_MS: Long = 400L
        const val ALPHA: Float = 0.3f
        const val MIN_SPEED: Float = 0.5f
        const val MAX_SPEED: Float = 2f
    }
}
