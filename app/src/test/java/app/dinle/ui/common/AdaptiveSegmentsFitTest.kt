package app.dinle.ui.common

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dinle.ui.ALL_LOCALES
import app.dinle.ui.FontAdvances
import app.dinle.ui.localeStrings
import app.dinle.ui.reader.CONTENTS_TAB_PADDING_DP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device finding: "Person / a" and "Standa / rd" on Voice cast in German. Every segmented choice of the app, in every
 * shipped language, measured with real glyph widths: a row is used only while the longest words fit.
 * `StringResourcesTest` holds the stacked fallback's budget at 200%.
 */
class AdaptiveSegmentsFitTest {
    /** [insetDp]: the margins and card padding around the row, both sides together. */
    private class Row(val name: String, val keys: List<String>, val insetDp: Float, val padding: Dp = SEGMENT_PADDING, val check: Boolean = true)

    private val rows = listOf(
        Row("voice cast", listOf("cast_mode_single", "cast_mode_multi", "cast_mode_default"), insetDp = 32f),
        Row("settings narration", listOf("cast_mode_single", "cast_mode_multi"), insetDp = 64f),
        Row("rhythm", listOf("prosody_calm", "prosody_natural", "prosody_brisk"), insetDp = 64f),
        Row(
            "contents",
            listOf("contents_tab_chapters", "contents_tab_bookmarks", "contents_tab_quotes"),
            insetDp = 48f,
            padding = CONTENTS_TAB_PADDING_DP.dp,
            check = false,
        ),
        Row("page turn", listOf("page_flip_vertical", "page_flip_horizontal"), insetDp = 48f),
        Row("quote export", listOf("quotes_export_plain", "quotes_export_markdown"), insetDp = 48f),
        Row("pronunciation", listOf("pron_tab_global", "pron_tab_books"), insetDp = 32f),
    )

    private fun wordDp(label: String, sizeSp: Float, scale: Float): Float =
        segmentWords(label).maxOf { FontAdvances.BOLD.widthSp(it, sizeSp) } * scale

    private fun inOneRow(row: Row, language: String, widthDp: Float, scale: Float): Boolean {
        val strings = localeStrings(language)
        val words = row.keys.map { wordDp(strings.getValue(it), LABEL_SP, scale) }
        return segmentedLabelsFit(words, widthDp - row.insetDp, segmentReservedWidth(row.padding, row.check).value)
    }

    @Test
    fun voiceCastStacksWhereItsWordsUsedToBreak() {
        val voiceCast = rows.first()
        for (language in listOf("de", "tr")) {
            assertFalse(language, inOneRow(voiceCast, language, widthDp = 360f, scale = 1.3f))
        }
        ALL_LOCALES.forEach { assertFalse(it, inOneRow(voiceCast, it, widthDp = 411f, scale = 2.0f)) }
    }

    @Test
    fun shortLabelsKeepTheRowAtTheDefaultSize() {
        for (row in rows) for (language in ALL_LOCALES) {
            assertTrue("${row.name} $language", inOneRow(row, language, widthDp = 411f, scale = 1.0f) || row.name == "voice cast")
        }
        assertTrue(inOneRow(rows.first(), "en", widthDp = 411f, scale = 1.0f))
    }

    @Test
    fun aRowNeedsRoomForItsCheckMark() {
        assertEquals(50.dp, segmentReservedWidth(12.dp, showCheck = true))
        assertEquals(16.dp, segmentReservedWidth(8.dp, showCheck = false))
    }

    @Test
    fun wordsBreakAtSpacesOnly() {
        assertEquals(listOf("Use", "default"), segmentWords("Use default"))
        assertEquals(listOf("a\u00A0b"), segmentWords(" a\u00A0b "))
        assertEquals(emptyList<String>(), segmentWords(""))
    }

    private companion object {
        const val LABEL_SP = 14f
    }
}
