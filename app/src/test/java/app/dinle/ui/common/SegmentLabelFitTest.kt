package app.dinle.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PR #35 device finding: at 200% in Turkish "Persona / Karakter sesleri" spilled past its segment. Material 3 1.5.0
 * lays a segment's content out as `iconSlot + labelWidth` and places the label after the slot (half of it when no
 * check shows), but measures the label with the full width. [segmentLabelMaxWidth] sets the slot aside first.
 */
class SegmentLabelFitTest {
    private val density = 2.75f
    private val slotPx = ((18 + 8) * density).toInt() // SegmentedButtonDefaults.IconSize + Material's IconSpacing

    /** Material's own arithmetic: where the label's right edge lands inside the padded content box. */
    private fun rightEdge(labelWidth: Int, checked: Boolean): Int = slotPx + (if (checked) 0 else -slotPx / 2) + labelWidth

    @Test
    fun aLabelThatFillsTheSegmentStaysInsideItCheckedOrNot() {
        // A 360 dp phone, two segments, 24 dp sheet margins and 12 dp padding a side: about 132 dp of content each.
        val inner = ((360 - 48) / 2 - 24) * density.toInt()
        val wrapped = segmentLabelMaxWidth(inner, slotPx) // a wrapping label takes all the width it is offered
        assertTrue(rightEdge(wrapped, checked = true) <= inner)
        assertTrue(rightEdge(wrapped, checked = false) <= inner)
        // Unfixed, the label took the whole inner width and ran over by the slot.
        assertEquals(slotPx, rightEdge(inner, checked = true) - inner)
    }

    @Test
    fun aShortLabelIsUntouched() {
        val inner = 400
        val short = 120 // "Sona" at 100%: well under the cap, measured at its own width
        assertTrue(short <= segmentLabelMaxWidth(inner, slotPx))
    }

    @Test
    fun theCapIsNeverNegativeAndUnboundedStaysUnbounded() {
        assertEquals(0, segmentLabelMaxWidth(10, slotPx))
        assertEquals(Int.MAX_VALUE, segmentLabelMaxWidth(Int.MAX_VALUE, slotPx, bounded = false))
    }
}
