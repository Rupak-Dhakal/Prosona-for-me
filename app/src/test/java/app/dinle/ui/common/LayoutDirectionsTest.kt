package app.dinle.ui.common

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.LayoutDirection.Ltr
import androidx.compose.ui.unit.LayoutDirection.Rtl
import app.dinle.core.model.BookLanguage
import app.dinle.ui.reader.paging.TapZone
import app.dinle.ui.reader.paging.tapZone
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The UI's, the book's and time's direction stay apart in every combination of the first two. */
class LayoutDirectionsTest {
    /** A composition that emits no nodes: enough for what a CompositionLocal reads. */
    private object NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun onClear() = Unit
    }

    /** What [LocalLayoutDirection] reads inside [wrap], in an app whose UI runs in [ui]. */
    private fun directionIn(ui: LayoutDirection, wrap: @Composable (content: @Composable () -> Unit) -> Unit): LayoutDirection {
        var seen: LayoutDirection? = null
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(NoNodes, recomposer)
        try {
            composition.setContent {
                CompositionLocalProvider(LocalLayoutDirection provides ui) { wrap { seen = LocalLayoutDirection.current } }
            }
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
        return checkNotNull(seen)
    }

    private val both = listOf(Ltr, Rtl)

    @Test fun aRightToLeftBookInALeftToRightUi() {
        val canvas = directionIn(Ltr) { BookDirection(isRtl = true, it) }
        assertEquals(Rtl, canvas)
        assertEquals(TapZone.NEXT_PAGE, tapZone(10f, 400f, rtl = canvas == Rtl))
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(390f, 400f, rtl = canvas == Rtl))
    }

    @Test fun aLeftToRightBookInARightToLeftUi() {
        val canvas = directionIn(Rtl) { BookDirection(isRtl = false, it) }
        assertEquals(Ltr, canvas)
        assertEquals(TapZone.PREVIOUS_PAGE, tapZone(10f, 400f, rtl = canvas == Rtl))
        assertEquals(TapZone.NEXT_PAGE, tapZone(390f, 400f, rtl = canvas == Rtl))
    }

    @Test fun theCanvasNeverFollowsTheUi() {
        for (ui in both) {
            assertEquals(Rtl, directionIn(ui) { BookDirection(isRtl = true, it) })
            assertEquals(Ltr, directionIn(ui) { BookDirection(isRtl = false, it) })
        }
    }

    @Test fun aDialogOverThePagesIsTheUisAgain() {
        for (ui in both) for (book in listOf(true, false)) {
            assertEquals(ui, directionIn(ui) { content -> BookDirection(book) { UiDirection(content) } })
            assertEquals(ui, directionIn(ui) { content -> BookDirection(!book) { BookDirection(book) { UiDirection(content) } } })
        }
        for (ui in both) assertEquals(ui, directionIn(ui) { UiDirection(it) })
    }

    @Test fun theTransportIsLeftToRightEverywhere() {
        for (ui in both) {
            assertEquals(Ltr, directionIn(ui) { MediaDirection(it) })
            for (book in listOf(true, false)) {
                assertEquals(Ltr, directionIn(ui) { content -> BookDirection(book) { MediaDirection(content) } })
            }
        }
    }

    @Test fun everyShippedBookLanguageIsLeftToRight() {
        BookLanguage.entries.forEach { assertFalse("$it", it.isRtl) }
    }

    @Test fun progressFillsFromTheStartEdge() {
        assertEquals(0f..100f, progressSpan(0.25f, 400f, Ltr))
        assertEquals(300f..400f, progressSpan(0.25f, 400f, Rtl))
        for (direction in both) {
            assertEquals(0f..400f, progressSpan(3f, 400f, direction))
            for (none in listOf(0f, -1f, Float.NaN)) progressSpan(none, 400f, direction).let { assertEquals(0f, it.endInclusive - it.start, 0f) }
        }
    }

    @Test fun bookTextInTheChromeKeepsItsOwnOrderOnTheUisEdge() {
        assertEquals(TextStyle(textDirection = TextDirection.Content, textAlign = TextAlign.Left), TextStyle().forBookText(Ltr))
        assertEquals(TextStyle(textDirection = TextDirection.Content, textAlign = TextAlign.Right), TextStyle().forBookText(Rtl))
        assertEquals(TextDirection.Ltr, TextStyle().forFigures().textDirection)
    }
}
