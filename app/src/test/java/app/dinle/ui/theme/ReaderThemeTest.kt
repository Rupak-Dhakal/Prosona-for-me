package app.dinle.ui.theme

import app.dinle.data.ReaderTheme
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderThemeTest {
    /** v1.5.2 §2.4: only AUTO looks at the app palette; every fixed reader theme ignores it. */
    @Test fun resolveTable() {
        Palette.entries.forEach { app ->
            assertEquals("AUTO on $app", app, ReaderTheme.AUTO.resolve(app))
            assertEquals("PAPER on $app", Palette.PAPER, ReaderTheme.PAPER.resolve(app))
            assertEquals("SEPIA on $app", Palette.SEPIA, ReaderTheme.SEPIA.resolve(app))
            assertEquals("NIGHT on $app", Palette.NIGHT, ReaderTheme.NIGHT.resolve(app))
            assertEquals("BLACK on $app", Palette.BLACK, ReaderTheme.BLACK.resolve(app))
        }
    }

    @Test fun lightness() {
        assertEquals(listOf(true, true, false, false), listOf(Palette.PAPER, Palette.SEPIA, Palette.NIGHT, Palette.BLACK).map { it.isLight })
    }
}
