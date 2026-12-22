package app.dinle.core.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0 Wave B: a reader types bare letters, and the hit is still the book's own, vocalized characters. */
class ArabicSearchTest {
    private fun hits(query: String, text: String): List<Pair<Int, String>> = runBlocking {
        BookTextSearcher().search(query, 1) { SearchChapter(0, "1", text) }
    }.hits.map { it.charOffset to text.substring(it.charOffset, it.charOffset + it.matchLength) }

    @Test
    fun harakatAndTatweelNeverHideAWord() {
        val text = "قَرَأَ مُحَمَّدٌ الكِتَابَ. ثم كتب مـحـمـد رسالة، ومحمد نائم."
        val expected = listOf("مُحَمَّدٌ", "مـحـمـد", "محمد").map { text.indexOf(it) to it }
        assertEquals(expected.map { it.second }, hits("محمد", text).map { it.second })
        assertEquals(expected[0], hits("محمد", text)[0])
        assertEquals(expected[1], hits("محمد", text)[1])
        assertEquals("a vocalized query finds the bare word too", hits("محمد", text), hits("مُحَمَّد", text))
        assertEquals(listOf(text.indexOf("مُحَمَّدٌ") to "مُحَمَّدٌ الكِتَابَ"), hits("محمد  الكتاب", text))
    }

    @Test
    fun lettersOftenWrittenAsEachOther() {
        val text = "ذهب أحمد إلى مدرسة في آخر المدينة"
        assertEquals(listOf(4 to "أحمد"), hits("احمد", text))
        assertEquals(listOf(9 to "إلى"), hits("الي", text))
        assertEquals(listOf(13 to "مدرسة"), hits("مدرسه", text))
        assertEquals(listOf(text.indexOf("آخر") to "آخر"), hits("اخر", text))
        assertEquals("decomposed", listOf(0 to "ا\u0654حمد"), hits("أحمد", "ا\u0654حمد"))
        assertTrue("و and ؤ are not", hits("مومن", "مؤمن").isEmpty())
    }

    @Test
    fun mixedArabicLatinAndDigits() {
        val text = "صدر iPhone 15 عام ٢٠٢٣، وكَتَبَ عنه Café Noir."
        assertEquals(listOf(4 to "iPhone 15 عام ٢٠٢٣"), hits("iphone ١٥ عام 2023", text))
        assertEquals(listOf(text.indexOf("كَتَبَ") to "كَتَبَ عنه Café"), hits("كتب عنه cafe", text))
    }

    /** A shaped glyph is one character of the book and several letters of the word. */
    @Test
    fun shapedGlyphsAreFoundWhole() {
        assertEquals(listOf(2 to "ﺳﻼم"), hits("سلام", "و ﺳﻼم"))
        assertEquals(listOf(2 to "ﺳﻼم"), hits("ﺳﻼﻡ", "و ﺳﻼم"))
        assertEquals(listOf(0 to "ﷺ هنا"), hits("صلى الله عليه وسلم هنا", "ﷺ هنا"))
    }

    @Test
    fun theSnippetMarksTheMatchAndMarksAloneFindNothing() {
        val text = "في البدء كَانَتْ\u200F الكلمة"
        val hit = runBlocking { BookTextSearcher().search("كانت", 1) { SearchChapter(0, "1", text) } }.hits.single()
        assertEquals("كَانَتْ", hit.snippet.substring(hit.snippetMatchStart, hit.snippetMatchStart + hit.snippetMatchLength))
        assertTrue(hits("\u064E\u0651\u0640", text).isEmpty())
    }
}
