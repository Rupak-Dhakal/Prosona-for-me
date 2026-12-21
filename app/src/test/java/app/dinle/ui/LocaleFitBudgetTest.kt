package app.dinle.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spanish and German in the fixed slots of a 360 dp phone at font scales 1.0, 1.3 and 2.0, by the estimate the other
 * fit tests use (0.6 em per glyph, which overstates Roboto Medium by about 20 %). Real widths are NEEDS-DEVICE.
 * The Listen | Sync | Read bar and the Contents tabs are pinned in their own tests.
 */
class LocaleFitBudgetTest {
    private val scales = listOf(1.0f, 1.3f, 2.0f)

    private fun widthDp(text: String, sizeSp: Float, scale: Float): Float = text.length * sizeSp * scale * 0.6f

    private fun check(keys: List<String>, sizeSp: Float, roomDp: Float, scales: List<Float> = this.scales) {
        for (language in FITTED_LOCALES) {
            val strings = localeStrings(language)
            for (key in keys) {
                val label = strings.getValue(key)
                for (scale in scales) {
                    assertTrue("$language $key at $scale: $label", widthDp(label, sizeSp, scale) <= roomDp)
                }
            }
        }
    }

    /** From 1.5 the voice pill has a row of its own: 360 - 24 (row padding) - 46 (pill padding, icon, gap). */
    @Test fun listenBarVoicePill() = check(
        listOf("engine_quality", "engine_quality_lowered", "engine_eco", "engine_eco_auto"),
        sizeSp = 12f,
        roomDp = 290f,
    )

    /** Three tabs, one line each, ellipsized: 120 dp apiece. */
    @Test fun bottomNavigation() = check(listOf("tab_now", "tab_library", "tab_journal"), sizeSp = 12f, roomDp = 120f)

    /**
     * Narration, Rhythm and page-turn segments wrap between words, never by design inside one. Ten glyphs is the
     * budget English and Turkish already hold for these rows.
     */
    @Test fun segmentLabels() {
        val keys = listOf(
            "cast_mode_single", "cast_mode_multi", "cast_mode_default",
            "prosody_calm", "prosody_natural", "prosody_brisk",
            "page_flip_vertical", "page_flip_horizontal",
        )
        for (language in FITTED_LOCALES) {
            val strings = localeStrings(language)
            keys.forEach { assertTrue("$language $it", strings.getValue(it).length <= 10) }
        }
    }

    /**
     * SpeedRow and PauseScaleRow: the label wraps beside the value, so its longest word must fit what the value leaves
     * (360 - 2 x 16 padding - a five-glyph value at 14 sp and 2.0, 84 dp = 244 dp).
     */
    @Test fun settingsSliderRowLabelsBreakBetweenWords() {
        for (language in FITTED_LOCALES) {
            val strings = localeStrings(language)
            for (key in listOf("settings_speed", "settings_pause")) {
                val longest = strings.getValue(key).split(' ').maxBy { it.length }
                for (scale in scales) {
                    assertTrue("$language $key at $scale: $longest", widthDp(longest, 16f, scale) <= 244f)
                }
            }
        }
    }

    /** The speaker pill ellipsizes by design; its fixed words stay about as short as English "Lighter voice". */
    @Test fun speakerPillParts() {
        for (language in FITTED_LOCALES) {
            val strings = localeStrings(language)
            listOf("cast_narrator", "engine_quality", "engine_eco").forEach {
                assertTrue("$language $it", strings.getValue(it).length <= 14)
            }
        }
    }
}
