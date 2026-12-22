package app.dinle.core.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0 Wave B: Devanagari hits land on the exact characters of the book, whatever joiners either side has. */
class HindiSearchTest {
    private val zwj = "\u200D"

    private fun hits(query: String, text: String): List<Pair<Int, String>> = runBlocking {
        BookTextSearcher().search(query, 1) { SearchChapter(0, "1", text) }
    }.hits.map { it.charOffset to text.substring(it.charOffset, it.charOffset + it.matchLength) }

    @Test
    fun joinersNeverHideAWord() {
        val text = "क्या? क्${zwj}या। रक्\u200Cषा क्या"
        val expected = listOf(0 to "क्या", 6 to "क्${zwj}या", 20 to "क्या")
        assertEquals(expected, hits("क्या", text))
        assertEquals(expected, hits("क्${zwj}या", text))
        assertEquals(listOf(13 to "रक्\u200Cषा"), hits("रक्षा", text))
        assertEquals(listOf(6 to "क्${zwj}या। रक्\u200Cषा"), hits("क्या।  रक्षा", text))
    }

    /** U+095B is composed on some keyboards; NFC writes it, like the book, as ज and a nukta. */
    @Test
    fun aComposedNuktaLetterFindsTheBooksSpelling() {
        val text = "यह ज\u093Cिंदगी है, पढ\u093Cो।"
        assertEquals(listOf(3 to "ज\u093Cिंदगी"), hits("\u095Bिंदगी", text))
        assertEquals(listOf(15 to "पढ\u093Cो"), hits("प\u095Dो", text))
    }

    @Test
    fun theSnippetMarksTheMatchToo() {
        val text = "एक दिन क्${zwj}या हुआ"
        val hit = runBlocking { BookTextSearcher().search("क्या", 1) { SearchChapter(0, "1", text) } }.hits.single()
        assertEquals("क्${zwj}या", hit.snippet.substring(hit.snippetMatchStart, hit.snippetMatchStart + hit.snippetMatchLength))
    }

    @Test
    fun everyDevanagariCharFoldsToItself() {
        for (c in '\u0900'..'\u097F') assertEquals(c, TurkishFold.fold(c))
    }
}
