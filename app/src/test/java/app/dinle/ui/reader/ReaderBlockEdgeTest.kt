package app.dinle.ui.reader

import androidx.compose.ui.unit.LayoutDirection.Ltr
import androidx.compose.ui.unit.LayoutDirection.Rtl
import org.junit.Assert.assertEquals
import org.junit.Test

/** The quote bar and the saved-sentence mark hang on the edge a line starts from. */
class ReaderBlockEdgeTest {
    private val width = 600f

    @Test fun theQuoteBarLiesOnTheStartEdge() {
        assertEquals(0f, startBarX(width, barWidth = 4f, outset = 0f, Ltr), 0f)
        assertEquals(596f, startBarX(width, barWidth = 4f, outset = 0f, Rtl), 0f)
    }

    @Test fun theSavedMarkStandsInTheStartMarginOutsideTheText() {
        // 2 dp wide, 10 dp out, at 2x: x = -20..-16 as since v1.2, mirrored to 616..620 beyond the right edge.
        assertEquals(-20f, startBarX(width, barWidth = 4f, outset = 20f, Ltr), 0f)
        assertEquals(616f, startBarX(width, barWidth = 4f, outset = 20f, Rtl), 0f)
    }

    @Test fun rightToLeftIsTheExactMirror() {
        for (outset in listOf(0f, 7f, 20f)) {
            assertEquals(width - startBarX(width, 4f, outset, Ltr) - 4f, startBarX(width, 4f, outset, Rtl), 0f)
        }
    }
}
