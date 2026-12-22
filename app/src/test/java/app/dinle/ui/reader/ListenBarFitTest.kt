package app.dinle.ui.reader

import androidx.compose.ui.unit.dp
import app.dinle.ui.ALL_LOCALES
import app.dinle.ui.FontAdvances
import app.dinle.ui.common.PILL_ICON_DP
import app.dinle.ui.common.PILL_ICON_GAP_DP
import app.dinle.ui.common.PILL_ICON_SIDE_DP
import app.dinle.ui.common.PILL_LABEL_SIDE_DP
import app.dinle.ui.common.pillWidth
import app.dinle.ui.localeStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device finding: "+ Vo…" / "Do…" in Spanish, "+ Ha…" / "Sc…" in German. On a 360 dp phone the voice pill gets what the
 * speed and sleep pills leave, measured with real glyph widths (slightly wide, see [FontAdvances]).
 */
class ListenBarFitTest {
    private val oneRowScales = listOf(1.0f, 1.15f, 1.29f)

    private fun textDp(text: String, scale: Float): Float = FontAdvances.BOLD.widthSp(text, 12f) * scale + text.length * 0.5f * scale

    private fun pillDp(textDp: Float): Float = PILL_ICON_SIDE_DP + PILL_ICON_DP + PILL_ICON_GAP_DP + textDp + PILL_LABEL_SIDE_DP

    /** The voice pill's room for text in one row; [sleep] null: the timer is off and shows the moon in a 48 dp target. */
    private fun voiceRoomDp(sleep: String?, scale: Float): Float {
        val sleepDp = sleep?.let { pillDp(textDp(it, scale)) } ?: 48f
        val left = 360f - 2 * DOCK_SIDE_PADDING_DP - 2 * DOCK_PILL_GAP_DP - pillDp(textDp("1.0×", scale)) - sleepDp
        return left - pillDp(0f)
    }

    @Test
    fun theVoiceNameIsWholeWhileSleepIsOffOrShowsATime() {
        for (language in ALL_LOCALES) {
            val strings = localeStrings(language)
            for (key in listOf("engine_quality", "engine_eco", "engine_quality_lowered")) for (scale in oneRowScales) {
                val name = strings.getValue(key)
                assertTrue("$language $scale off: $name", textDp(name, scale) <= voiceRoomDp(null, scale))
            }
            assertTrue(language, textDp(strings.getValue("engine_quality"), 1.15f) <= voiceRoomDp("23:45", 1.15f))
        }
    }

    /** "Lighter voice · auto" was cut in seven languages: beside "Chapter" the speed pill now gives up its icon for it. */
    @Test
    fun theSafetyNetsNameIsWholeBesideAnEndOfChapterTimer() {
        for (language in ALL_LOCALES) {
            val strings = localeStrings(language)
            val label = { text: String -> textDp(text, 1.0f).dp }
            val row = pillWidth(label(strings.getValue("engine_eco_auto")), icon = true) + pillWidth(label("1.2×"), icon = false) +
                pillWidth(label(strings.getValue("dock_sleep_chapter_end")), icon = true) + DOCK_PILL_GAP_DP.dp * 2
            // FontAdvances is a little wider than the phone's Roboto Medium; what it overstates here stays under 5 %.
            assertTrue("$language $row", row <= (360 - 2 * DOCK_SIDE_PADDING_DP).dp * 1.05f)
        }
    }

    /**
     * A set timer may still ellipsize a long name near the 1.3 threshold. The worst case is "Hauptstimme" at 1.29 beside
     * a 12-hour time, which keeps about two thirds ("Hauptsti…"), not the two letters it had.
     */
    @Test
    fun aSetTimerNeverSqueezesTheVoiceNameToAStub() {
        for (language in ALL_LOCALES) {
            val strings = localeStrings(language)
            for (sleep in listOf(strings.getValue("dock_sleep_chapter_end"), "11:45 PM")) for (scale in oneRowScales) {
                val name = textDp(strings.getValue("engine_quality"), scale)
                assertTrue("$language $scale $sleep", voiceRoomDp(sleep, scale) >= name * 0.6f)
            }
        }
    }

    @Test
    fun inTwoRowsSpeedAndSleepFitTheirRowAt200Percent() {
        for (language in ALL_LOCALES) {
            val sleep = localeStrings(language).getValue("dock_sleep_chapter_end")
            val used = pillDp(textDp("1.0×", 2.0f)) + DOCK_PILL_GAP_DP + pillDp(textDp(sleep, 2.0f))
            assertTrue(language, used <= 360f - 2 * DOCK_SIDE_PADDING_DP)
        }
    }

    @Test
    fun theRowsFollowTheFontScaleAlone() {
        assertEquals(1, dockStatusRows(1.0f))
        assertEquals(1, dockStatusRows(1.29f))
        assertEquals(2, dockStatusRows(1.3f))
        assertEquals(2, dockStatusRows(2.0f))
    }
}
