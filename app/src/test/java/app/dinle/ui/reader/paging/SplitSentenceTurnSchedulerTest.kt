package app.dinle.ui.reader.paging

import app.dinle.core.model.SegmentRef
import app.dinle.core.tts.PlaybackStatus.BUFFERING
import app.dinle.core.tts.PlaybackStatus.IDLE
import app.dinle.core.tts.PlaybackStatus.PAUSED
import app.dinle.core.tts.PlaybackStatus.PLAYING
import app.dinle.core.tts.PlaybackStatus.PREPARING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitSentenceTurnSchedulerTest {
    private val delta = 1e-4f

    // Pages start at 0, 15, 30, 45.
    private val slices = listOf(PageSlice(0, 15), PageSlice(15, 30), PageSlice(30, 45), PageSlice(45, 60))

    // ---- turns ----

    @Test fun twoPageSentenceAt1x() {
        val s = SplitSentenceTurnScheduler()
        // [5, 35) at 15 cps: 2000 ms; boundaries 15 (ratio 1/3) and 30 (ratio 5/6).
        assertEquals(listOf(PageTurn(1, 667), PageTurn(2, 1667)), s.turnsFor(slices, 5, 35, 1f))
        // [0, 30) at 15 cps: 2000 ms; the boundary 15 is the midpoint.
        assertEquals(listOf(PageTurn(1, 1000)), s.turnsFor(slices, 0, 30, 1f))
    }

    @Test fun twoPageSentenceAt1_5x() {
        val s = SplitSentenceTurnScheduler()
        // 30 chars at 22.5 cps = 1333.33 ms; half of it is 666.67.
        assertEquals(listOf(PageTurn(1, 667)), s.turnsFor(slices, 0, 30, 1.5f))
    }

    @Test fun threePageSentenceGivesTwoTurnsInOrder() {
        val s = SplitSentenceTurnScheduler()
        assertEquals(listOf(PageTurn(1, 1000), PageTurn(2, 2000)), s.turnsFor(slices, 0, 45, 1f))
        assertEquals(listOf(PageTurn(1, 667), PageTurn(2, 1333)), s.turnsFor(slices, 0, 45, 1.5f))
        // [10, 50): 40 chars, 2667 ms at 1x; boundaries at 5, 20 and 35 chars in.
        assertEquals(
            listOf(PageTurn(1, 333), PageTurn(2, 1333), PageTurn(3, 2333)),
            s.turnsFor(slices, 10, 50, 1f),
        )
    }

    @Test fun boundariesAtTheSentenceEdgesAreIgnored() {
        val s = SplitSentenceTurnScheduler()
        assertEquals(emptyList<PageTurn>(), s.turnsFor(slices, 15, 30, 1f)) // exactly one page
        assertEquals(emptyList<PageTurn>(), s.turnsFor(slices, 16, 29, 1f))
        assertEquals(listOf(PageTurn(2, 1000)), s.turnsFor(slices, 15, 45, 1f)) // 15 is segStart, 45 is segEnd
    }

    @Test fun degenerateInputsGiveNoTurns() {
        val s = SplitSentenceTurnScheduler()
        assertEquals(emptyList<PageTurn>(), s.turnsFor(emptyList(), 0, 30, 1f))
        assertEquals(emptyList<PageTurn>(), s.turnsFor(slices, 30, 30, 1f))
        assertEquals(emptyList<PageTurn>(), s.turnsFor(slices, 35, 5, 1f))
        assertNull(s.nextTurn(emptyList(), 0, 30, 1f, 0))
    }

    @Test fun nextTurnSkipsPagesAlreadyShown() {
        val s = SplitSentenceTurnScheduler()
        assertEquals(PageTurn(1, 1000), s.nextTurn(slices, 0, 45, 1f, currentPage = 0))
        assertEquals(PageTurn(2, 2000), s.nextTurn(slices, 0, 45, 1f, currentPage = 1))
        assertNull(s.nextTurn(slices, 0, 45, 1f, currentPage = 2))
        assertNull(s.nextTurn(slices, 0, 45, 1f, currentPage = 3))
        assertNull(s.nextTurn(slices, 16, 29, 1f, currentPage = 1)) // no boundary inside
    }

    // ---- rate and calibration ----

    @Test fun rateScalesWithClampedSpeed() {
        val s = SplitSentenceTurnScheduler()
        assertEquals(15f, s.charsPerSecond(1f), delta)
        assertEquals(22.5f, s.charsPerSecond(1.5f), delta)
        assertEquals(30f, s.charsPerSecond(5f), delta) // clamped to 2x
        assertEquals(7.5f, s.charsPerSecond(0.1f), delta) // clamped to 0.5x
    }

    @Test fun calibrationMovesTheRateByAMovingAverage() {
        val s = SplitSentenceTurnScheduler()
        s.recordSentence(chars = 40, audibleMs = 2000, speed = 1f) // 20 cps
        assertEquals(16.5f, s.charsPerSecond(1f), delta) // 15 + 0.3 × 5
        s.recordSentence(chars = 40, audibleMs = 1000, speed = 2f) // 40 cps at 2x = 20 cps at 1x
        assertEquals(17.55f, s.charsPerSecond(1f), delta)
        assertEquals(35.1f, s.charsPerSecond(2f), delta)
        // The calibrated rate drives the turns: 30 chars at 17.55 cps = 1709.4 ms, half is 854.7.
        assertEquals(listOf(PageTurn(1, 855)), s.turnsFor(slices, 0, 30, 1f))
    }

    @Test fun calibrationClampsTheRate() {
        val fast = SplitSentenceTurnScheduler()
        repeat(50) { fast.recordSentence(chars = 400, audibleMs = 400, speed = 1f) } // 1000 cps
        assertEquals(40f, fast.charsPerSecond(1f), delta)
        val slow = SplitSentenceTurnScheduler()
        repeat(50) { slow.recordSentence(chars = 20, audibleMs = 100_000, speed = 1f) } // 0.2 cps
        assertEquals(6f, slow.charsPerSecond(1f), delta)
        val custom = SplitSentenceTurnScheduler(defaultCps = 100f, minCps = 6f, maxCps = 40f)
        assertEquals(40f, custom.charsPerSecond(1f), delta) // the default itself is clamped
    }

    @Test fun shortSentencesAreIgnored() {
        val s = SplitSentenceTurnScheduler()
        s.recordSentence(chars = 19, audibleMs = 5000, speed = 1f)
        s.recordSentence(chars = 200, audibleMs = 399, speed = 1f)
        assertEquals(15f, s.charsPerSecond(1f), delta)
        s.recordSentence(chars = 20, audibleMs = 400, speed = 1f) // exactly at both limits: counted
        assertTrue(s.charsPerSecond(1f) > 15f)
    }

    // ---- clock ----

    private val a = SegmentRef(2, 7)
    private val next = SegmentRef(2, 8)

    @Test fun clockAccruesOnlyWhilePlaying() {
        val c = SentenceClock()
        assertNull(c.onState(BUFFERING, a, 1f, nowMs = 0))
        assertEquals(0L, c.elapsedMs(500))
        c.onState(PLAYING, a, 1f, nowMs = 500)
        assertEquals(300L, c.elapsedMs(800))
        c.onState(BUFFERING, a, 1f, nowMs = 1000) // an underrun mid-sentence: not audible
        assertEquals(500L, c.elapsedMs(1500))
        c.onState(PLAYING, a, 1f, nowMs = 2000)
        assertEquals(700L, c.elapsedMs(2200))
    }

    @Test fun pauseThenResumeContinues() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, nowMs = 400)
        assertEquals(400L, c.elapsedMs(10_000))
        c.onState(PLAYING, a, 1f, nowMs = 10_000)
        assertEquals(500L, c.elapsedMs(10_100))
        // Paused at some point, so the sentence does not calibrate.
        assertNull(c.onState(PLAYING, next, 1f, nowMs = 11_000))
    }

    @Test fun pauseThenBufferingRestartsTheSentence() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, nowMs = 400)
        c.onState(BUFFERING, a, 1f, nowMs = 5000)
        assertEquals(0L, c.elapsedMs(5000))
        c.onState(PLAYING, a, 1f, nowMs = 5200)
        assertEquals(300L, c.elapsedMs(5500))
        assertNull(c.onState(PLAYING, next, 1f, nowMs = 6000))
    }

    @Test fun pauseThenPreparingRestartsTheSentence() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, nowMs = 400)
        c.onState(PREPARING, a, 1f, nowMs = 5000)
        c.onState(PLAYING, a, 1f, nowMs = 6000)
        assertEquals(100L, c.elapsedMs(6100))
    }

    @Test fun speedChangeResetsAndIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        c.onState(PLAYING, a, 1.5f, nowMs = 700)
        assertEquals(100L, c.elapsedMs(800))
        assertNull(c.onState(PLAYING, next, 1.5f, nowMs = 1000))
        // The next sentence starts clean at the new speed.
        val done = c.onState(PLAYING, SegmentRef(2, 9), 1.5f, nowMs = 2500)
        assertEquals(CompletedSentence(next, 1500, 1.5f), done)
    }

    @Test fun cleanSentenceIsReportedWithItsAudibleTime() {
        val c = SentenceClock()
        c.onState(PREPARING, a, 1.25f, nowMs = 0)
        c.onState(PLAYING, a, 1.25f, nowMs = 300)
        c.onState(BUFFERING, a, 1.25f, nowMs = 1000)
        c.onState(PLAYING, a, 1.25f, nowMs = 1200)
        val done = c.onState(PLAYING, next, 1.25f, nowMs = 2000)
        assertEquals(CompletedSentence(a, 1500, 1.25f), done)
        assertEquals(0L, c.elapsedMs(2000)) // the new sentence starts at 0
        assertEquals(250L, c.elapsedMs(2250))
    }

    @Test fun skipIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        assertNull(c.onState(PLAYING, SegmentRef(2, 9), 1f, nowMs = 1000))
        assertEquals(0L, c.elapsedMs(1000))
        val c2 = SentenceClock()
        c2.onState(PLAYING, a, 1f, nowMs = 0)
        assertNull(c2.onState(PLAYING, SegmentRef(2, 6), 1f, nowMs = 1000)) // backwards
    }

    @Test fun chapterChangeIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, SegmentRef(2, 40), 1f, nowMs = 0)
        assertNull(c.onState(PLAYING, SegmentRef(3, 0), 1f, nowMs = 1000))
        assertNull(c.onState(PLAYING, SegmentRef(4, 1), 1f, nowMs = 2000)) // index + 1, but another chapter
    }

    @Test fun stopIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        assertNull(c.onState(IDLE, null, 1f, nowMs = 1000))
        assertEquals(0L, c.elapsedMs(2000))
        c.onState(PLAYING, a, 1f, nowMs = 3000)
        c.onState(IDLE, a, 1f, nowMs = 3500)
        assertNull(c.onState(PLAYING, next, 1f, nowMs = 4000))
    }

    @Test fun clockFeedsTheScheduler() {
        val c = SentenceClock()
        val s = SplitSentenceTurnScheduler()
        c.onState(PLAYING, a, 1f, nowMs = 0)
        val done = c.onState(PLAYING, next, 1f, nowMs = 2000)
        assertNotNull(done)
        s.recordSentence(chars = 40, audibleMs = done!!.audibleMs, speed = done.speed)
        assertEquals(16.5f, s.charsPerSecond(1f), delta)
    }

    // ---- spec v3: the planned trailing pause is not reading time ----

    @Test fun aParagraphPauseDoesNotSlowTheCalibratedRate() {
        val s = SplitSentenceTurnScheduler()
        // 200 chars of speech in 10 s (20 cps), then CALM's 820 ms paragraph pause before the next sentence starts.
        s.recordSentence(chars = 200, audibleMs = 10_820, speed = 1f, trailingPauseMs = 820)
        assertEquals(16.5f, s.charsPerSecond(1f), delta) // as for 20 cps; with the pause counted it would be 15.95
    }

    @Test fun aSectionPauseDoesNotSlowTheCalibratedRate() {
        val s = SplitSentenceTurnScheduler()
        s.recordSentence(chars = 200, audibleMs = 11_050, speed = 1f, trailingPauseMs = 1_050)
        assertEquals(16.5f, s.charsPerSecond(1f), delta)
        val counted = SplitSentenceTurnScheduler()
        counted.recordSentence(chars = 200, audibleMs = 11_050, speed = 1f) // the pause counted as speech
        assertTrue(counted.charsPerSecond(1f) < 16f)
    }

    @Test fun thePauseIsRemovedAtTheSpeedItWasPlannedFor() {
        val s = SplitSentenceTurnScheduler()
        // At 2x: 200 chars in 5 s of speech (40 cps = 20 at 1x) and a 410 ms paragraph pause (820 / 2).
        s.recordSentence(chars = 200, audibleMs = 5_410, speed = 2f, trailingPauseMs = 410)
        assertEquals(16.5f, s.charsPerSecond(1f), delta)
    }

    @Test fun aPauseLongerThanTheMeasuredTimeLeavesNoSample() {
        val s = SplitSentenceTurnScheduler()
        s.recordSentence(chars = 200, audibleMs = 1_000, speed = 1f, trailingPauseMs = 1_050) // a clipped measurement
        s.recordSentence(chars = 200, audibleMs = 1_200, speed = 1f, trailingPauseMs = 820) // 380 ms of speech: too short
        assertEquals(15f, s.charsPerSecond(1f), delta)
        // A negative pause counts as none: the whole 1,000 ms is speech (200 cps, folded in and clamped to 40).
        s.recordSentence(chars = 200, audibleMs = 1_000, speed = 1f, trailingPauseMs = -50)
        assertEquals(40f, s.charsPerSecond(1f), delta)
    }
}
