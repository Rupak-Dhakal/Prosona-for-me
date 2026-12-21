package app.dinle.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.data.AccentPalette
import app.dinle.ui.FITTED_LOCALES
import app.dinle.ui.common.segmentedLabelsFit
import app.dinle.ui.localeStrings
import app.dinle.ui.theme.Palette
import app.dinle.ui.theme.colorSchemeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 3-mode reader's layout budgets, by estimate (real glyph widths are NEEDS-DEVICE), with deliberately pessimistic
 * numbers: 0.6 em per glyph (Roboto Medium averages about 0.5), a 360 dp phone at density 2.75.
 */
class ReaderModeLayoutTest {
    private val density = 2.75f
    private val emPerGlyph = 0.6f
    private val rowWidthPx = (360f - 2 * MODE_BAR_SIDE_PADDING_DP) * density
    private val segmentPaddingPx = (2 * MODE_SEGMENT_PADDING_DP + 2 * 1f) * density
    private val iconPx = (MODE_ICON_DP + MODE_ICON_GAP_DP) * density

    private val english = listOf("Listen", "Sync", "Read")
    private val turkish = listOf("Dinle", "Takip", "Oku")

    private val translated = FITTED_LOCALES.map { language ->
        val strings = localeStrings(language)
        listOf("reader_mode_listen", "reader_mode_sync", "reader_mode_read").map { strings.getValue(it) }
    }

    private fun widthsPx(labels: List<String>, sizeSp: Float, scale: Float, besideIcon: Boolean): List<Float> =
        labels.map { it.length * sizeSp * scale * emPerGlyph * density + if (besideIcon) iconPx else 0f }

    @Test
    fun atNormalSizeEveryLabelFitsBesideItsIconAtFullSize() {
        for (labels in listOf(english, turkish) + translated) {
            assertTrue(segmentedLabelsFit(widthsPx(labels, 14f, 1.0f, besideIcon = true), rowWidthPx, segmentPaddingPx))
            assertTrue(segmentedLabelsFit(widthsPx(labels, 14f, 1.3f, besideIcon = true), rowWidthPx, segmentPaddingPx))
        }
    }

    @Test
    fun at200PercentTheStackedLabelsFitAtTheMinimumSizeSoNothingClips() {
        assertTrue(2.0f >= MODE_BAR_LARGE_FONT_SCALE)
        for (labels in listOf(english, turkish) + translated) {
            assertTrue(segmentedLabelsFit(widthsPx(labels, MODE_LABEL_MIN_SP, 2.0f, besideIcon = false), rowWidthPx, segmentPaddingPx))
        }
    }

    @Test
    fun theBarHeightDependsOnTheFontScaleAloneNeverOnTheMode() {
        assertEquals(48.dp, modeBarRowHeight(1.0f))
        assertEquals(48.dp, modeBarRowHeight(1.3f))
        assertEquals(72.dp, modeBarRowHeight(1.5f))
        assertEquals(72.dp, modeBarRowHeight(2.0f))
    }

    @Test
    fun theStackedRowIsTallEnoughForAnIconAndOneLineAt200Percent() {
        // 18 dp icon + labelLarge's 20 sp line at 2.0 (40 dp) + 2 × 4 dp padding = 66 dp ≤ 72 dp.
        assertTrue(MODE_ICON_DP + 20f * 2.0f + 2 * 4f <= modeBarRowHeight(2.0f).value)
    }

    @Test
    fun amoledKeepsEveryModeSurfacePureBlackForEveryAccent() {
        for (accent in AccentPalette.entries) {
            assertEquals("$accent", Color.Black, colorSchemeFor(Palette.BLACK, accent).readerModeSurface())
        }
    }

    @Test
    fun theModeSurfaceIsThePaletteBackgroundElsewhere() {
        for (palette in Palette.entries) {
            val scheme = colorSchemeFor(palette)
            assertEquals("$palette", scheme.background, scheme.readerModeSurface())
        }
    }

    @Test
    fun theStageStacksOnAPortraitPhoneAndGoesSideBySideInLandscapeOrWhenShort() {
        assertFalse(listenStageSideBySide(360f, 740f))
        assertTrue(listenStageSideBySide(740f, 360f))
        assertTrue(listenStageSideBySide(360f, 500f)) // split screen
    }

    @Test
    fun theCoverLeavesTheControlsMostOfTheScreen() {
        val stacked = listenStageCoverWidth(360f, 740f, sideBySide = false)
        assertTrue(stacked <= 360f * 0.62f)
        assertTrue(stacked * 3f / 2f <= 740f * 0.42f + 0.01f)
        val beside = listenStageCoverWidth(740f, 360f, sideBySide = true)
        assertTrue(beside <= 740f * 0.4f)
        assertTrue(beside * 3f / 2f <= 360f * 0.8f + 0.01f)
    }

    private fun book(vararg chars: Int) = Book(
        id = BookId("b"),
        title = "T",
        author = null,
        language = BookLanguage.EN,
        chapters = chars.mapIndexed { i, c -> Chapter(i, "c$i.xhtml", "C$i", c, chars.take(i).sum()) },
        coverPath = null,
        textVersion = 2,
    )

    @Test
    fun bookProgressCountsTheChaptersBeforeAndTheOffsetIn() {
        val b = book(100, 300, 600)
        assertEquals(0f, bookFraction(b, 0, 0)!!, 0.0001f)
        assertEquals(0.25f, bookFraction(b, 1, 150)!!, 0.0001f)
        assertEquals(1f, bookFraction(b, 2, 10_000)!!, 0.0001f)
        assertNull(bookFraction(b, 7, 0))
        assertNull(bookFraction(book(0), 0, 0))
    }

    @Test
    fun theReadPercentNeverClaimsTheEndEarly() {
        assertEquals(0, readPercent(0f))
        assertEquals(42, readPercent(0.4299f))
        assertEquals(99, readPercent(0.9999f))
        assertEquals(100, readPercent(1f))
    }
}
