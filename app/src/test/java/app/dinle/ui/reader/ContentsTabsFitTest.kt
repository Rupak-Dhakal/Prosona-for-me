package app.dinle.ui.reader

import app.dinle.ui.FITTED_LOCALES
import app.dinle.ui.localeStrings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §13.5 / §13.8 edge case 5: the three Contents tab labels on a 360 dp phone at font scale 1.3, by estimate. The real
 * glyph widths need a device (NEEDS-DEVICE); this documents the budget with deliberately pessimistic numbers.
 *
 * - Row width: 360 dp minus the sheet's 24 dp side padding on each side = 312 dp, i.e. 104 dp per button.
 * - Per button: [CONTENTS_TAB_PADDING_DP] on each side plus 1 dp of border on each side.
 * - A label: glyphs × size (sp) × font scale × 0.6 em per glyph. Roboto Medium averages about 0.5 em on these
 *   words, so 0.6 overstates every label by ~20 %.
 * - Density 2.75 (a common 360 dp phone, 990 px wide); the check runs in px like `segmentedLabelsFit` expects.
 */
class ContentsTabsFitTest {
    private val density = 2.75f
    private val fontScale = 1.3f
    private val emPerGlyph = 0.6f
    private val rowWidthPx = (360f - 2 * 24f) * density
    private val paddingPerItemPx = (2 * CONTENTS_TAB_PADDING_DP + 2 * 1f) * density

    private val turkish = listOf("Bölümler", "Yer İmleri", "Alıntılar")
    private val english = listOf("Chapters", "Bookmarks", "Quotes")

    private fun widthsPx(labels: List<String>, sizeSp: Float, scale: Float = fontScale): List<Float> =
        labels.map { it.length * sizeSp * scale * emPerGlyph * density }

    private fun fits(labels: List<String>, sizeSp: Float, scale: Float = fontScale): Boolean =
        segmentedLabelsFit(widthsPx(labels, sizeSp, scale), rowWidthPx, paddingPerItemPx)

    @Test
    fun atTheMinimumAutoSizeEveryLabelFitsAtScale1_3() {
        assertTrue(fits(turkish, CONTENTS_TAB_LABEL_MIN_SP))
        assertTrue(fits(english, CONTENTS_TAB_LABEL_MIN_SP))
    }

    @Test
    fun spanishAndGermanTabsFitAtEveryFontScale() {
        for (language in FITTED_LOCALES) {
            val strings = localeStrings(language)
            val labels = listOf("contents_tab_chapters", "contents_tab_bookmarks", "contents_tab_quotes")
                .map { strings.getValue(it) }
            for (scale in listOf(1.0f, 1.3f, 2.0f)) {
                assertTrue("$language $scale $labels", fits(labels, CONTENTS_TAB_LABEL_MIN_SP, scale))
            }
        }
    }

    @Test
    fun atFullLabelLargeSizeThePessimisticEstimateOverflowsSoAutoSizeIsNeeded() {
        // 10 glyphs × 14 sp × 1.3 × 0.6 = 109 dp against 86 dp: without the step-down "Yer İmleri" could clip.
        assertFalse(fits(turkish, 14f))
        // At scale 1.0 even the pessimistic estimate fits at full size: the shrink only engages for large text.
        assertTrue(fits(turkish, 14f, scale = 1.0f))
    }

    @Test
    fun theDefaultMaterialPaddingWouldNotLeaveEnoughRoom() {
        // Material's 24 dp a side leaves 54 dp; even the 10 sp floor (78 dp) would clip, hence the 8 dp padding.
        val defaultPaddingPx = (2 * 24f + 2 * 1f) * density
        assertFalse(segmentedLabelsFit(widthsPx(turkish, CONTENTS_TAB_LABEL_MIN_SP), rowWidthPx, defaultPaddingPx))
    }

    @Test
    fun theFloorHoldsUpToAboutScale1_4() {
        // The documented limit of the floor: past ~1.43× the pessimistic "Yer İmleri" no longer fits at 10 sp.
        assertTrue(fits(turkish, CONTENTS_TAB_LABEL_MIN_SP, scale = 1.4f))
        assertFalse(fits(turkish, CONTENTS_TAB_LABEL_MIN_SP, scale = 1.5f))
    }
}
