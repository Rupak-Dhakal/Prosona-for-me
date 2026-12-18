package app.dinle.ui.reader.paging

import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.prosody.ProsodyPreset.BRISK
import app.dinle.core.prosody.ProsodyPreset.CALM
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
        assertNull(c.onState(BUFFERING, a, 1f, CALM, 1f, nowMs = 0))
        assertEquals(0L, c.elapsedMs(500))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 500)
        assertEquals(300L, c.elapsedMs(800))
        c.onState(PAUSED, a, 1f, CALM, 1f, nowMs = 1000) // not audible
        assertEquals(500L, c.elapsedMs(1500))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 2000)
        assertEquals(700L, c.elapsedMs(2200))
    }

    @Test fun pauseThenResumeContinues() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, CALM, 1f, nowMs = 400)
        assertEquals(400L, c.elapsedMs(10_000))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 10_000)
        assertEquals(500L, c.elapsedMs(10_100))
        // Paused at some point, so the sentence does not calibrate.
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 11_000))
    }

    @Test fun pauseThenBufferingRestartsTheSentence() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, CALM, 1f, nowMs = 400)
        c.onState(BUFFERING, a, 1f, CALM, 1f, nowMs = 5000)
        assertEquals(0L, c.elapsedMs(5000))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 5200)
        assertEquals(300L, c.elapsedMs(5500))
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 6000))
    }

    @Test fun pauseThenPreparingRestartsTheSentence() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PAUSED, a, 1f, CALM, 1f, nowMs = 400)
        c.onState(PREPARING, a, 1f, CALM, 1f, nowMs = 5000)
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 6000)
        assertEquals(100L, c.elapsedMs(6100))
    }

    @Test fun speedChangeResetsAndIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PLAYING, a, 1.5f, CALM, 1f, nowMs = 700)
        assertEquals(100L, c.elapsedMs(800))
        assertNull(c.onState(PLAYING, next, 1.5f, CALM, 1f, nowMs = 1000))
        // The next sentence starts clean at the new speed.
        val done = c.onState(PLAYING, SegmentRef(2, 9), 1.5f, CALM, 1f, nowMs = 2500)
        assertEquals(CompletedSentence(next, 1500, 1.5f, CALM, 1f), done)
    }

    @Test fun cleanSentenceIsReportedWithItsAudibleTime() {
        val c = SentenceClock()
        c.onState(PREPARING, a, 1.25f, CALM, 1f, nowMs = 0)
        c.onState(PLAYING, a, 1.25f, CALM, 1f, nowMs = 300)
        val done = c.onState(PLAYING, next, 1.25f, CALM, 1f, nowMs = 2000)
        assertEquals(CompletedSentence(a, 1700, 1.25f, CALM, 1f), done)
        assertEquals(0L, c.elapsedMs(2000)) // the new sentence starts at 0
        assertEquals(250L, c.elapsedMs(2250))
    }

    @Test fun skipIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        assertNull(c.onState(PLAYING, SegmentRef(2, 9), 1f, CALM, 1f, nowMs = 1000))
        assertEquals(0L, c.elapsedMs(1000))
        val c2 = SentenceClock()
        c2.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        assertNull(c2.onState(PLAYING, SegmentRef(2, 6), 1f, CALM, 1f, nowMs = 1000)) // backwards
    }

    @Test fun chapterChangeIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, SegmentRef(2, 40), 1f, CALM, 1f, nowMs = 0)
        assertNull(c.onState(PLAYING, SegmentRef(3, 0), 1f, CALM, 1f, nowMs = 1000))
        assertNull(c.onState(PLAYING, SegmentRef(4, 1), 1f, CALM, 1f, nowMs = 2000)) // index + 1, but another chapter
    }

    @Test fun stopIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        assertNull(c.onState(IDLE, null, 1f, CALM, 1f, nowMs = 1000))
        assertEquals(0L, c.elapsedMs(2000))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 3000)
        c.onState(IDLE, a, 1f, CALM, 1f, nowMs = 3500)
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 4000))
    }

    @Test fun clockFeedsTheScheduler() {
        val c = SentenceClock()
        val s = SplitSentenceTurnScheduler()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        val done = c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 2000)
        assertNotNull(done)
        assertEquals(0.90f, done!!.speed, delta)
        s.recordSentence(chars = 40, audibleMs = done.audibleMs, speed = done.speed)
        // 40 chars in 2 s at tempo 0.90 is 22.2 cps at 1x: 15 + 0.3 × (22.2 − 15).
        assertEquals(15f + 0.3f * (20f / 0.90f - 15f), s.charsPerSecond(1f), delta)
    }

    // ---- spec v3: the planned trailing pause is not reading time ----

    @Test fun aParagraphPauseDoesNotSlowTheCalibratedRate() {
        val s = SplitSentenceTurnScheduler()
        // 200 chars of speech in 10 s (20 cps), then CALM's 580 ms paragraph pause before the next sentence starts.
        s.recordSentence(chars = 200, audibleMs = 10_580, speed = 1f, trailingPauseMs = 580)
        assertEquals(16.5f, s.charsPerSecond(1f), delta) // as for 20 cps; with the pause counted, about 16.17
    }

    @Test fun aSectionPauseDoesNotSlowTheCalibratedRate() {
        val s = SplitSentenceTurnScheduler()
        s.recordSentence(chars = 200, audibleMs = 10_700, speed = 1f, trailingPauseMs = 700) // CALM's section pause
        assertEquals(16.5f, s.charsPerSecond(1f), delta)
        val counted = SplitSentenceTurnScheduler()
        counted.recordSentence(chars = 200, audibleMs = 10_700, speed = 1f) // the pause counted as speech
        assertTrue(counted.charsPerSecond(1f) < 16.2f) // about 16.11
    }

    @Test fun commaBreathsStayInTheSentencesTimeSoATurnInsideABreathingSentenceIsNotEarly() {
        // v1.7.1: 150 chars spoken in 10,000 ms with two 180 ms comma breaths inside, then a 400 ms trailing pause.
        val s = SplitSentenceTurnScheduler()
        repeat(30) { s.recordSentence(chars = 150, audibleMs = 10_760, speed = 1f, trailingPauseMs = 400) }
        // Only the trailing pause is taken out; the breaths are inside the sentence, so they are part of its rate.
        assertEquals(150f / 10.36f, s.charsPerSecond(1f), 0.01f)
        // A page boundary halfway through is turned halfway through the 10,360 ms heard, not at 5,000 ms (early).
        val turn = s.turnsFor(listOf(PageSlice(0, 75), PageSlice(75, 150)), segStart = 0, segEnd = 150, speed = 1f).single()
        assertEquals(5_180.0, turn.atAudibleMs.toDouble(), 10.0)
    }

    @Test fun thePauseIsRemovedAtTheSpeedItWasPlannedFor() {
        val s = SplitSentenceTurnScheduler()
        // At 2x: 200 chars in 5 s of speech (40 cps = 20 at 1x) and a 290 ms paragraph pause (580 / 2).
        s.recordSentence(chars = 200, audibleMs = 5_290, speed = 2f, trailingPauseMs = 290)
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

    // ---- A3.1 P1-2: the clock times each sentence under the prosody it was heard with ----

    @Test fun aPresetChangeMidSentenceResetsTheClockAndIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PLAYING, a, 1f, BRISK, 1f, nowMs = 700) // restartAt: the sentence starts over at the new tempo
        assertEquals(100L, c.elapsedMs(800))
        assertNull(c.onState(PLAYING, next, 1f, BRISK, 1f, nowMs = 1000))
    }

    @Test fun aPauseScaleChangeMidSentenceResetsTheClockAndIsNotClean() {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PLAYING, a, 1f, CALM, 1.5f, nowMs = 700)
        assertEquals(100L, c.elapsedMs(800))
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1.5f, nowMs = 1000))
        // The next sentence is timed clean under the new scale.
        val done = c.onState(PLAYING, SegmentRef(2, 9), 1f, CALM, 1.5f, nowMs = 2500)
        assertEquals(CompletedSentence(next, 1500, 1f, CALM, 1.5f), done)
    }

    @Test fun bufferingOnTheSameSentenceRestartsItsClock() {
        // Voice, cast and prosody restarts in place publish BUFFERING on the same sentence; so does an underrun.
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(BUFFERING, a, 1f, CALM, 1f, nowMs = 600)
        assertEquals(0L, c.elapsedMs(650))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 700)
        assertEquals(200L, c.elapsedMs(900))
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 2000))
    }

    @Test fun preparingOnTheSameSentenceRestartsItsClock() {
        // An engine switch restarts the sentence with PREPARING.
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        c.onState(PREPARING, a, 1f, CALM, 1f, nowMs = 600)
        assertEquals(0L, c.elapsedMs(650))
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 1600)
        assertEquals(100L, c.elapsedMs(1700))
        assertNull(c.onState(PLAYING, next, 1f, CALM, 1f, nowMs = 3000))
    }

    @Test fun aSentenceCompletedInTheSameEmissionAsAProsodyChangeKeepsItsOwnProsody() {
        // combine(listen, settings) can deliver the next sentence and the new settings in one emission.
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, CALM, 1f, nowMs = 0)
        val done = c.onState(PLAYING, next, 1.25f, BRISK, 0.8f, nowMs = 2000)
        assertEquals(CompletedSentence(a, 2000, 1f, CALM, 1f), done)
        assertEquals(0.90f, done!!.speed, delta)
        // The new sentence starts clean under the new settings.
        val then = c.onState(PLAYING, SegmentRef(2, 9), 1.25f, BRISK, 0.8f, nowMs = 3000)
        assertEquals(CompletedSentence(next, 1000, 1.25f, BRISK, 0.8f), then)
        assertEquals(1.3125f, then!!.speed, delta) // 1.25 × 1.05
    }

    @Test fun calibratedTempoTeachesTheSameRateUnderEveryPreset() {
        // An engine reading 20 cps at tempo 1: 200 chars take 200 / (20 × 0.90) s under CALM, 200 / (20 × 1.05) s under BRISK.
        val calmMs = 11_111L
        val briskMs = 9_524L
        val calm = timedSentence(CALM, calmMs)
        val brisk = timedSentence(BRISK, briskMs)
        assertEquals(0.90f, calm.speed, delta)
        assertEquals(1.05f, brisk.speed, delta)
        val fromCalm = SplitSentenceTurnScheduler().apply { recordSentence(200, calm.audibleMs, calm.speed) }
        val fromBrisk = SplitSentenceTurnScheduler().apply { recordSentence(200, brisk.audibleMs, brisk.speed) }
        assertEquals(16.5f, fromCalm.charsPerSecond(1f), 1e-3f) // a 20 cps sample folded into 15
        assertEquals(16.5f, fromBrisk.charsPerSecond(1f), 1e-3f)
        // Turns are scheduled at the tempo the rate was measured against: one rate serves both presets, and BRISK's
        // turn comes earlier by exactly the tempo ratio.
        val wholeSentence = listOf(PageSlice(0, 100), PageSlice(100, 200))
        val calmTurn = fromCalm.turnsFor(wholeSentence, 0, 200, ProsodyPlanner.calibrateTempo(1f, CALM)).single()
        val briskTurn = fromBrisk.turnsFor(wholeSentence, 0, 200, ProsodyPlanner.calibrateTempo(1f, BRISK)).single()
        assertEquals(1.05 / 0.90, calmTurn.atAudibleMs.toDouble() / briskTurn.atAudibleMs, 1e-3)
        // Measured against the user's 1x instead, the two presets would teach two different rates.
        val raw = SplitSentenceTurnScheduler().apply { recordSentence(200, calmMs, 1f) }
        val rawBrisk = SplitSentenceTurnScheduler().apply { recordSentence(200, briskMs, 1f) }
        assertTrue(rawBrisk.charsPerSecond(1f) - raw.charsPerSecond(1f) > 0.5f)
    }

    private fun timedSentence(preset: ProsodyPreset, ms: Long): CompletedSentence {
        val c = SentenceClock()
        c.onState(PLAYING, a, 1f, preset, 1f, nowMs = 0)
        return c.onState(PLAYING, next, 1f, preset, 1f, nowMs = ms)!!
    }
}
