package app.dinle.core.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0 Wave B: Russian ё is found as е, Ukrainian letters stay apart, and hits keep their exact offsets. */
class CyrillicFoldTest {
    private fun hits(query: String, text: String): List<Pair<Int, String>> = runBlocking {
        BookTextSearcher().search(query, 1) { SearchChapter(0, "1", text) }
    }.hits.map { it.charOffset to text.substring(it.charOffset, it.charOffset + it.matchLength) }

    @Test
    fun yoAndYeFindEachOther() {
        val text = "Ещё ёлка. ЁЛКА и елка."
        val expected = listOf(4 to "ёлка", 10 to "ЁЛКА", 17 to "елка")
        assertEquals(expected, hits("елка", text))
        assertEquals(expected, hits("Ёлка", text))
        assertEquals(listOf(0 to "Ещё"), hits("еще", text))
    }

    @Test
    fun ukrainianLettersStayApart() {
        assertEquals("іїєґй иеги", TurkishFold.fold("ІЇЄҐЙ ИЕГИ"))
        assertEquals(listOf(0 to "Їжак"), hits("їжак", "Їжак, іжак, ижак."))
        assertEquals(listOf(6 to "ґрати"), hits("ґрати", "грати ґрати"))
        assertEquals(listOf(5 to "мій"), hits("мій", "мои, мій, мии"))
    }

    /** A keyboard or a paste may send й and ї as a letter and a mark; they are not и and і. */
    @Test
    fun aDecomposedQueryKeepsItsLetters() {
        assertEquals(listOf(5 to "мой"), hits("мои\u0306", "мои, мой"))
        assertEquals(listOf(6 to "їсти"), hits("і\u0308сти", "істи, їсти"))
        assertEquals(listOf(0 to "ёлка"), hits("е\u0308лка", "ёлка"))
        assertEquals(listOf(0 to "замок"), hits("за\u0301мок", "замок"))
    }

    @Test
    fun everyCyrillicCharFoldsToOneChar() {
        for (c in '\u0400'..'\u04FF') {
            val expected = when (c) {
                'ё', 'Ё', 'ѐ', 'Ѐ' -> 'е'
                'ѝ', 'Ѝ' -> 'и'
                else -> c.lowercaseChar()
            }
            assertEquals(expected, TurkishFold.fold(c))
        }
    }
}
