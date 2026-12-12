package app.dinle.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dinle.data.AppTheme
import app.dinle.data.ReaderTheme
import app.dinle.data.Settings
import app.dinle.ui.reader.ReaderBrightness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

/** v1.5.2 §2.2–§2.4: AppTheme → app palette → system-bar icons, reader AUTO and the brightness slot. */
class AppThemeResolutionTest {
    private val systemStates = listOf(false, true)

    @Test fun defaultIsSystem() {
        assertEquals(AppTheme.SYSTEM, Settings().appTheme)
    }

    @Test fun resolveTable() {
        val expected = mapOf(
            (AppTheme.SYSTEM to false) to Palette.PAPER,
            (AppTheme.SYSTEM to true) to Palette.NIGHT,
            (AppTheme.PAPER to false) to Palette.PAPER,
            (AppTheme.PAPER to true) to Palette.PAPER,
            (AppTheme.NIGHT to false) to Palette.NIGHT,
            (AppTheme.NIGHT to true) to Palette.NIGHT,
            (AppTheme.AMOLED to false) to Palette.BLACK,
            (AppTheme.AMOLED to true) to Palette.BLACK,
        )
        assertEquals(AppTheme.entries.size * systemStates.size, expected.size)
        expected.forEach { (input, palette) -> assertEquals("$input", palette, input.first.resolve(input.second)) }
    }

    /** The app chrome never shows Sepia: that one is a reader-only theme. */
    @Test fun theAppNeverResolvesToSepia() {
        AppTheme.entries.forEach { theme ->
            systemStates.forEach { dark -> assertTrue("$theme/$dark", theme.resolve(dark) != Palette.SEPIA) }
        }
    }

    /** §2.3: bar icons are dark exactly when the resolved theme is Paper, whatever the phone's own setting. */
    @Test fun systemBarIconsFollowTheResolvedTheme() {
        AppTheme.entries.forEach { theme ->
            systemStates.forEach { dark ->
                val palette = theme.resolve(dark)
                assertEquals("$theme/$dark", palette == Palette.PAPER, palette.isLight)
            }
        }
        // The two on-device cases of §5.5.
        assertEquals(false, AppTheme.NIGHT.resolve(systemDark = false).isLight)
        assertEquals(false, AppTheme.AMOLED.resolve(systemDark = false).isLight)
        assertEquals(true, AppTheme.PAPER.resolve(systemDark = true).isLight)
    }

    /** §2.4: AUTO books follow the resolved app theme, not the raw system setting. */
    @Test fun readerAutoFollowsTheAppTheme() {
        val expected = mapOf(
            AppTheme.PAPER to Palette.PAPER,
            AppTheme.NIGHT to Palette.NIGHT,
            AppTheme.AMOLED to Palette.BLACK,
        )
        expected.forEach { (theme, palette) ->
            systemStates.forEach { dark -> assertEquals("$theme/$dark", palette, ReaderTheme.AUTO.resolve(theme.resolve(dark))) }
        }
        assertEquals(Palette.PAPER, ReaderTheme.AUTO.resolve(AppTheme.SYSTEM.resolve(systemDark = false)))
        assertEquals(Palette.NIGHT, ReaderTheme.AUTO.resolve(AppTheme.SYSTEM.resolve(systemDark = true)))
    }

    @Test fun aFixedReaderThemeIgnoresTheAppTheme() {
        ReaderTheme.entries.filter { it != ReaderTheme.AUTO }.forEach { reader ->
            val palettes = AppTheme.entries.flatMap { theme -> systemStates.map { reader.resolve(theme.resolve(it)) } }.toSet()
            assertEquals("$reader", 1, palettes.size)
        }
    }

    /** §2.4: the brightness memory reads the effective reader palette, so AUTO picks the slot of the app theme. */
    @Test fun autoReaderUsesTheAppThemesBrightnessSlot() {
        val s = Settings(brightnessAuto = false, lightBrightness = 0.8f, darkBrightness = 0.2f)
        fun window(theme: AppTheme, systemDark: Boolean): Float {
            val palette = ReaderTheme.AUTO.resolve(theme.resolve(systemDark))
            return ReaderBrightness.windowValue(s.brightnessAuto, palette, s.lightBrightness, s.darkBrightness)
        }
        assertEquals(0.2f, window(AppTheme.NIGHT, systemDark = false))
        assertEquals(0.2f, window(AppTheme.AMOLED, systemDark = false))
        assertEquals(0.8f, window(AppTheme.PAPER, systemDark = true))
        assertEquals(0.8f, window(AppTheme.SYSTEM, systemDark = false))
        assertEquals(0.2f, window(AppTheme.SYSTEM, systemDark = true))
        // A slider touch while AUTO sits on AMOLED lands in the dark slot only.
        val touched = ReaderBrightness.withManual(s, ReaderTheme.AUTO.resolve(AppTheme.AMOLED.resolve(false)), 0.4f)
        assertEquals(0.4f, touched.darkBrightness)
        assertEquals(0.8f, touched.lightBrightness)
    }

    /** §2.2: AMOLED is pure black with barely lifted cards and sheets. */
    @Test fun amoledSurfaces() {
        val c = colorSchemeFor(AppTheme.AMOLED.resolve(systemDark = false))
        assertEquals(Color(0xFF000000), c.background)
        assertEquals(Color(0xFF000000), c.surface)
        assertEquals(Color(0xFF0D0D0D), c.surfaceContainerLow)
        assertEquals(Color(0xFF141414), c.surfaceContainer)
    }

    /** §2.2: Ember and Eco moss keep WCAG AA (4.5:1) on every AMOLED surface they are drawn on; body text keeps 7:1. */
    @Test fun amoledAccentsKeepAaContrast() {
        val c = colorSchemeFor(Palette.BLACK)
        listOf(c.background, c.surfaceContainerLow, c.surfaceContainer, c.surfaceContainerHigh).forEachIndexed { i, bg ->
            check("primary on surface $i", c.primary, bg, 4.5)
            check("tertiary on surface $i", c.tertiary, bg, 4.5)
            check("onSurfaceVariant on surface $i", c.onSurfaceVariant, bg, 4.5)
            check("onSurface on surface $i", c.onSurface, bg, 7.0)
        }
        check("onPrimary on primary", c.onPrimary, c.primary, 4.5)
        check("onTertiary on tertiary", c.onTertiary, c.tertiary, 4.5)
    }

    private fun check(name: String, fg: Color, bg: Color, floor: Double) {
        val la = fg.luminance().toDouble()
        val lb = bg.luminance().toDouble()
        val r = (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
        assertTrue("$name: %.2f < %.1f".format(java.util.Locale.ROOT, r, floor), r >= floor)
    }
}
