package app.dinle.ui.navigation

import app.dinle.ui.ALL_LOCALES
import app.dinle.ui.FontAdvances
import app.dinle.ui.localeStrings
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `LocaleFitBudgetTest` pins the bottom bar by a 0.6 em estimate, which is too kind to wide Cyrillic: "Щоденник" passes it
 * and still loses its end on a phone. Here the same 120 dp slot at 200% is checked with real glyph widths.
 */
class BottomNavFitTest {
    @Test
    fun everyTabNameIsWholeAt200Percent() {
        for (language in ALL_LOCALES) {
            val strings = localeStrings(language)
            for (key in listOf("tab_now", "tab_library", "tab_journal")) {
                val label = strings.getValue(key)
                assertTrue("$language $label", FontAdvances.BOLD.widthSp(label, 12f) * 2.0f <= 360f / 3)
            }
        }
    }
}
