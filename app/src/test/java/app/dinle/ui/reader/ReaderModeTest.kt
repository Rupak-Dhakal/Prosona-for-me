package app.dinle.ui.reader

import app.dinle.ui.reader.ReaderMode.LISTEN
import app.dinle.ui.reader.ReaderMode.READ
import app.dinle.ui.reader.ReaderMode.SYNC
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderModeTest {

    // --- entry ---

    @Test
    fun aSilentBookOpensInReadWhateverWasUsedBefore() {
        for (last in listOf(null, LISTEN, SYNC, READ)) assertEquals("$last", READ, entryMode(last, active = false, paused = false))
    }

    @Test
    fun aPlayingBookOpensInSyncUnlessTheLastVisitWasOnTheListenStage() {
        assertEquals(SYNC, entryMode(null, active = true, paused = false))
        assertEquals(SYNC, entryMode(READ, active = true, paused = false))
        assertEquals(SYNC, entryMode(SYNC, active = true, paused = false))
        assertEquals(LISTEN, entryMode(LISTEN, active = true, paused = false))
    }

    @Test
    fun aPausedBookKeepsTheModeLastUsedElseRead() {
        assertEquals(READ, entryMode(null, active = false, paused = true))
        for (last in listOf(LISTEN, SYNC, READ)) assertEquals(last, entryMode(last, active = false, paused = true))
    }

    // --- the six switches ---

    @Test
    fun listenToSyncNeverTouchesAudioAndLandsOnTheHeardSentenceUnlessAlreadyFollowingIt() {
        assertEquals(ModeTransition.NONE, modeTransition(LISTEN, SYNC, active = true, heard = true, follow = true))
        assertEquals(ModeTransition(pause = false, anchorOnHeard = true), modeTransition(LISTEN, SYNC, active = true, heard = true, follow = false))
        assertEquals(ModeTransition(pause = false, anchorOnHeard = true), modeTransition(LISTEN, SYNC, active = false, heard = true, follow = true))
        assertEquals(ModeTransition.NONE, modeTransition(LISTEN, SYNC, active = false, heard = false, follow = true))
    }

    @Test
    fun syncToListenDoesNothing() {
        for (active in listOf(true, false)) for (follow in listOf(true, false)) {
            assertEquals(ModeTransition.NONE, modeTransition(SYNC, LISTEN, active, heard = true, follow = follow))
        }
    }

    @Test
    fun listenToReadPausesWhilePlayingAndAlwaysLandsOnTheHeardSentence() {
        assertEquals(ModeTransition(pause = true, anchorOnHeard = true), modeTransition(LISTEN, READ, active = true, heard = true, follow = true))
        // The stage hid the text: even a reader who had scrolled away before lands on what they heard.
        assertEquals(ModeTransition(pause = true, anchorOnHeard = true), modeTransition(LISTEN, READ, active = true, heard = true, follow = false))
        assertEquals(ModeTransition(pause = false, anchorOnHeard = true), modeTransition(LISTEN, READ, active = false, heard = true, follow = true))
        assertEquals(ModeTransition.NONE, modeTransition(LISTEN, READ, active = false, heard = false, follow = true))
    }

    @Test
    fun syncToReadPausesAndAnchorsOnlyWhileFollowingSoAScrolledReaderKeepsTheirPlace() {
        assertEquals(ModeTransition(pause = true, anchorOnHeard = true), modeTransition(SYNC, READ, active = true, heard = true, follow = true))
        assertEquals(ModeTransition(pause = true, anchorOnHeard = false), modeTransition(SYNC, READ, active = true, heard = true, follow = false))
        assertEquals(ModeTransition(pause = false, anchorOnHeard = false), modeTransition(SYNC, READ, active = false, heard = true, follow = false))
    }

    @Test
    fun readToListenAndReadToSyncNeverStartAudio() {
        for (to in listOf(LISTEN, SYNC)) for (active in listOf(true, false)) for (follow in listOf(true, false)) {
            assertEquals("$to", ModeTransition.NONE, modeTransition(READ, to, active, heard = true, follow = follow))
        }
    }

    @Test
    fun noSwitchEverResumesAndOnlyEnteringReadPauses() {
        for (from in ReaderMode.entries) for (to in ReaderMode.entries) for (active in listOf(true, false)) {
            val t = modeTransition(from, to, active, heard = true, follow = true)
            assertEquals("$from→$to", active && to == READ && from != READ, t.pause)
        }
    }

    @Test
    fun stayingInAModeIsNoTransition() {
        for (m in ReaderMode.entries) assertEquals(ModeTransition.NONE, modeTransition(m, m, active = true, heard = true, follow = false))
    }

    // --- external start ---

    @Test
    fun anExternalStartInReadMovesToSyncOnce() {
        assertEquals(SYNC, externalStartMode(READ, wasActive = false, isActive = true))
    }

    @Test
    fun onlyARisingEdgeCountsSoReturningToReadNeverLoops() {
        // Switching to READ while playing: still active until the pause lands, then paused. Neither is a start.
        assertNull(externalStartMode(READ, wasActive = true, isActive = true))
        assertNull(externalStartMode(READ, wasActive = true, isActive = false))
        assertNull(externalStartMode(READ, wasActive = false, isActive = false))
    }

    @Test
    fun aStartInListenOrSyncChangesNothing() {
        assertNull(externalStartMode(LISTEN, wasActive = false, isActive = true))
        assertNull(externalStartMode(SYNC, wasActive = false, isActive = true))
    }

    // --- chrome ---

    @Test
    fun listenAlwaysShowsChrome() {
        for (h in listOf(true, false)) for (hidden in listOf(true, false)) assertTrue(readerChromeVisible(LISTEN, h, hidden))
    }

    @Test
    fun readTogglesChromeInBothPageModes() {
        assertFalse(readerChromeVisible(READ, horizontal = false, hidden = true))
        assertFalse(readerChromeVisible(READ, horizontal = true, hidden = true))
        assertTrue(readerChromeVisible(READ, horizontal = false, hidden = false))
    }

    @Test
    fun syncKeepsTheV14RuleScrollAlwaysShowsPagesToggle() {
        assertTrue(readerChromeVisible(SYNC, horizontal = false, hidden = true))
        assertFalse(readerChromeVisible(SYNC, horizontal = true, hidden = true))
    }
}
