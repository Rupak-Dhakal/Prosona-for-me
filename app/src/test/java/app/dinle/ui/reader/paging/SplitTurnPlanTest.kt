package app.dinle.ui.reader.paging

import app.dinle.core.model.SegmentRef
import app.dinle.core.prosody.ProsodyPreset.CALM
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.PlaybackStatus.BUFFERING
import app.dinle.core.tts.PlaybackStatus.PAUSED
import app.dinle.core.tts.PlaybackStatus.PLAYING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** §13.1 wiring: when the split turn may run, what it waits for, and how follow hands over to it. */
class SplitTurnPlanTest {
    // Pages start at 0, 15, 30, 45.
    private val slices = listOf(PageSlice(0, 15), PageSlice(15, 30), PageSlice(30, 45), PageSlice(45, 60))
    private val scheduler = SplitSentenceTurnScheduler()
    private val here = SegmentRef(chapterIndex = 3, segmentIndex = 7)

    // ---- gating ----

    @Test fun armedOnlyWhilePlayingFollowingAndHere() {
        assertTrue(splitTurnArmed(PLAYING, follow = true, restorePending = false, audible = here, chapterIndex = 3))
    }

    @Test fun everyOtherStatusDisarms() {
        // BUFFERING and PREPARING are active but silent: counting through them would turn early.
        for (status in PlaybackStatus.entries.filter { it != PLAYING }) {
            assertFalse("$status", splitTurnArmed(status, follow = true, restorePending = false, audible = here, chapterIndex = 3))
        }
    }

    @Test fun followOffRestorePendingOrAnotherChapterDisarm() {
        // A user swipe, tap turn, scrubber or dialog jump turns follow off.
        assertFalse(splitTurnArmed(PLAYING, follow = false, restorePending = false, audible = here, chapterIndex = 3))
        assertFalse(splitTurnArmed(PLAYING, follow = true, restorePending = true, audible = here, chapterIndex = 3))
        assertFalse(splitTurnArmed(PLAYING, follow = true, restorePending = false, audible = here, chapterIndex = 4))
        assertFalse(splitTurnArmed(PLAYING, follow = true, restorePending = false, audible = null, chapterIndex = 3))
    }

    // ---- the wait ----

    @Test fun twoPageSentenceWaitsForTheProportionalTime() {
        // [0, 30) at 15 cps = 2000 ms; the boundary 15 is half way.
        val turns = scheduler.turnsFor(slices, 0, 30, 1f)
        assertEquals(PendingTurn(1, 1000), pendingSplitTurn(turns, currentPage = 0, elapsedMs = 0))
        assertEquals(PendingTurn(1, 400), pendingSplitTurn(turns, currentPage = 0, elapsedMs = 600))
    }

    @Test fun threePageSentenceTurnsTwiceOneAfterTheOther() {
        // [0, 45) at 15 cps = 3000 ms: turns at 1000 (page 1) and 2000 (page 2).
        val turns = scheduler.turnsFor(slices, 0, 45, 1f)
        assertEquals(PendingTurn(1, 1000), pendingSplitTurn(turns, currentPage = 0, elapsedMs = 0))
        // After the first turn settles the effect re-keys on the settled page and waits for the second.
        assertEquals(PendingTurn(2, 950), pendingSplitTurn(turns, currentPage = 1, elapsedMs = 1050))
        assertNull(pendingSplitTurn(turns, currentPage = 2, elapsedMs = 2100))
    }

    @Test fun aTurnAlreadyDueFiresAtOnce() {
        val turns = scheduler.turnsFor(slices, 0, 30, 1f)
        assertEquals(PendingTurn(1, 0), pendingSplitTurn(turns, currentPage = 0, elapsedMs = 5_000))
    }

    @Test fun aOnePageSentenceNeverTurns() {
        assertNull(pendingSplitTurn(scheduler.turnsFor(slices, 16, 29, 1f), currentPage = 1, elapsedMs = 0))
    }

    @Test fun aFasterSpeedShortensTheWait() {
        val at1x = pendingSplitTurn(scheduler.turnsFor(slices, 0, 30, 1f), 0, 0)!!
        val at2x = pendingSplitTurn(scheduler.turnsFor(slices, 0, 30, 2f), 0, 0)!!
        assertEquals(at1x.delayMs / 2, at2x.delayMs)
    }

    @Test fun pauseCancelsAndResumeContinuesFromTheHeardTime() {
        val clock = SentenceClock()
        clock.onState(PLAYING, here, 1f, CALM, 1f, nowMs = 0)
        assertEquals(PendingTurn(1, 1000), plan(clock.elapsedMs(0)))
        // Paused after 600 ms: the effect re-keys on the status and is disarmed.
        clock.onState(PAUSED, here, 1f, CALM, 1f, nowMs = 600)
        assertFalse(splitTurnArmed(PAUSED, true, false, here, 3))
        // Resumed 10 s later: only the 400 ms still to hear remain.
        clock.onState(PLAYING, here, 1f, CALM, 1f, nowMs = 10_600)
        assertEquals(PendingTurn(1, 400), plan(clock.elapsedMs(10_600)))
    }

    @Test fun speedChangeRestartsTheSentenceSoTheWaitStartsOver() {
        val clock = SentenceClock()
        clock.onState(PLAYING, here, 1f, CALM, 1f, nowMs = 0)
        clock.onState(PLAYING, here, 2f, CALM, 1f, nowMs = 800)
        // restartAt re-synthesizes from the sentence start: the full (faster) wait again.
        assertEquals(PendingTurn(1, 500), pendingSplitTurn(scheduler.turnsFor(slices, 0, 30, 2f), 0, clock.elapsedMs(800)))
    }

    @Test fun restartAfterALongPauseStartsOver() {
        val clock = SentenceClock()
        clock.onState(PLAYING, here, 1f, CALM, 1f, nowMs = 0)
        clock.onState(PAUSED, here, 1f, CALM, 1f, nowMs = 700)
        clock.onState(BUFFERING, here, 1f, CALM, 1f, nowMs = 60_000)
        assertFalse(splitTurnArmed(BUFFERING, true, false, here, 3))
        clock.onState(PLAYING, here, 1f, CALM, 1f, nowMs = 60_100)
        assertEquals(PendingTurn(1, 1000), plan(clock.elapsedMs(60_100)))
    }

    private fun plan(elapsed: Long): PendingTurn? = pendingSplitTurn(scheduler.turnsFor(slices, 0, 30, 1f), 0, elapsed)

    // ---- follow and the split turn never fight ----

    @Test fun followGoesToTheSentenceStartPageWhenNoTurnIsDue() {
        val turns = scheduler.turnsFor(slices, 0, 30, 1f)
        assertEquals(0, followVoiceTarget(slices, audibleStart = 0, turns = turns, elapsedMs = 0, currentPage = 2))
        assertNull(followVoiceTarget(slices, audibleStart = 0, turns = turns, elapsedMs = 0, currentPage = 0))
    }

    @Test fun followKeepsThePageTheSplitTurnReached() {
        // The turn moved the pager to page 1 at 1000 ms; follow re-runs at 1200 ms (resume, Return to audio, a fresh
        // pager after re-pagination): it stays on page 1 instead of pulling back to page 0.
        val turns = scheduler.turnsFor(slices, 0, 30, 1f)
        assertNull(followVoiceTarget(slices, audibleStart = 0, turns = turns, elapsedMs = 1200, currentPage = 1))
    }

    @Test fun followCatchesUpWithATurnThatBecameDue() {
        // Follow off (the user browsed) until 2500 ms into a three-page sentence: Return to audio lands on page 2.
        val turns = scheduler.turnsFor(slices, 0, 45, 1f)
        assertEquals(2, followVoiceTarget(slices, audibleStart = 0, turns = turns, elapsedMs = 2500, currentPage = 0))
    }

    @Test fun followReturnsToTheStartPageWhenTheSentenceRestarted() {
        // The clock went back to 0 (restart after a long pause): the voice reads page 0's part again.
        val turns = scheduler.turnsFor(slices, 0, 30, 1f)
        assertEquals(0, followVoiceTarget(slices, audibleStart = 0, turns = turns, elapsedMs = 0, currentPage = 1))
    }

    @Test fun followWithoutTurnsIsTheV14Rule() {
        for (start in listOf(0, 14, 15, 44, 59)) {
            for (current in slices.indices) {
                assertEquals(
                    "start $start on page $current",
                    followTargetPage(slices, start, current),
                    followVoiceTarget(slices, start, emptyList(), elapsedMs = 9_999, currentPage = current),
                )
            }
        }
        assertNull(followVoiceTarget(slices, null, emptyList(), 0, 0))
        assertNull(followVoiceTarget(emptyList(), 3, emptyList(), 0, 0))
    }

    @Test fun theTurnEffectAfterFollowLandsSchedulesTheNextPageOnly() {
        // Follow landed on page 1 at 1200 ms of a three-page sentence; the split turn now waits for page 2 only.
        val turns = scheduler.turnsFor(slices, 0, 45, 1f)
        assertNull(followVoiceTarget(slices, 0, turns, 1200, currentPage = 1))
        assertEquals(PendingTurn(2, 800), pendingSplitTurn(turns, currentPage = 1, elapsedMs = 1200))
    }
}
