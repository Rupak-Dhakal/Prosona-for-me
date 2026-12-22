package app.dinle.ui.reader.paging

import org.junit.Assert.assertEquals
import org.junit.Test

class TapZonesTest {
    private val width = 400f

    @Test
    fun leftQuarterTurnsBack() {
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(0f, width, rtl = false))
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(99.9f, width, rtl = false))
    }

    @Test
    fun middleHalfTogglesChromeBoundariesIncluded() {
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(100f, width, rtl = false)) // exactly 25 %
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(200f, width, rtl = false))
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(300f, width, rtl = false)) // exactly 75 %
    }

    @Test
    fun rightQuarterTurnsForward() {
        assertEquals(TapZone.NEXT_PAGE, tapZone(300.1f, width, rtl = false))
        assertEquals(TapZone.NEXT_PAGE, tapZone(400f, width, rtl = false))
    }

    @Test
    fun degenerateInputNeverTurnsAPage() {
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(10f, 0f, rtl = false))
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(Float.NaN, width, rtl = false))
    }

    @Test
    fun aRightToLeftBookTurnsForwardOnTheLeftAndBackOnTheRight() {
        assertEquals(TapZone.NEXT_PAGE, tapZone(0f, width, rtl = true))
        assertEquals(TapZone.NEXT_PAGE, tapZone(99.9f, width, rtl = true))
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(300.1f, width, rtl = true))
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(400f, width, rtl = true))
    }

    @Test
    fun theMiddleHalfIsTheSameInBothDirections() {
        for (x in 100..300) assertEquals("$x", TapZone.TOGGLE_CHROME, tapZone(x.toFloat(), width, rtl = true))
        for (x in 100..300) assertEquals("$x", TapZone.TOGGLE_CHROME, tapZone(x.toFloat(), width, rtl = false))
    }

    @Test
    fun rightToLeftIsTheExactMirror() {
        for (x in 0..400) assertEquals("$x", tapZone(x.toFloat(), width, rtl = false), tapZone(width - x, width, rtl = true))
    }

    @Test
    fun degenerateInputNeverTurnsAPageRightToLeftEither() {
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(10f, 0f, rtl = true))
        assertEquals(TapZone.TOGGLE_CHROME, tapZone(Float.NaN, width, rtl = true))
    }
}
