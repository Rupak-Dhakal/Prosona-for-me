package app.dinle.core.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0: Spanish and German letters fold like Turkish ones, and ß ↔ ss matches with exact hit offsets. */
class EsDeSearchTest {
    private val searcher = BookTextSearcher()

    private fun search(query: String, text: String): SearchResult =
        runBlocking { searcher.search(query, 1) { SearchChapter(0, "Kapitel 1", text) } }

    /** The text each hit points at, so a wrong offset or length shows up as the wrong word. */
    private fun matches(query: String, text: String): List<String> =
        search(query, text).hits.map { text.substring(it.charOffset, it.charOffset + it.matchLength) }

    @Test
    fun spanishAndGermanLettersFoldOneToOne() {
        assertEquals("aaeiounn", TurkishFold.fold("ÄáÉíÓúÑñ"))
        val s = "Mädchen, año, canción, ÁRBOL"
        assertEquals(s.length, TurkishFold.fold(s).length)
        assertEquals("ß", TurkishFold.fold("ẞ").toString())
    }

    @Test
    fun accentFreeQueriesFindAccentedWords() {
        assertEquals(listOf("Mädchen"), matches("madchen", "Das Mädchen lacht."))
        assertEquals(listOf("año"), matches("ano", "Fue un año largo."))
        assertEquals(listOf("canción", "CANCIÓN"), matches("cancion", "Una canción. Otra CANCIÓN."))
    }

    @Test
    fun ssFindsEszettAndBack() {
        val text = "Die Straße ist lang. Die Strasse ist kurz. STRAẞE!"
        assertEquals(listOf("Straße", "Strasse", "STRAẞE"), matches("strasse", text))
        assertEquals(listOf("Straße", "Strasse", "STRAẞE"), matches("Straße", text))
    }

    @Test
    fun eszettHitsKeepExactOffsets() {
        val text = "Er aß. Sie ass. Wir essen."
        val hits = search("ass", text).hits
        assertEquals(listOf(3, 11), hits.map { it.charOffset })
        assertEquals(listOf(2, 3), hits.map { it.matchLength })
        hits.forEach { hit ->
            val highlighted = hit.snippet.substring(hit.snippetMatchStart, hit.snippetMatchStart + hit.snippetMatchLength)
            assertEquals(text.substring(hit.charOffset, hit.charOffset + hit.matchLength), highlighted)
        }
    }

    @Test
    fun plainQueriesKeepThePlainScan() {
        assertEquals(listOf("Haus", "haus"), matches("haus", "Ein Haus, kein haus."))
        assertEquals(-1, searcher.eszettMatchLength("sß", 0, "ss"))
    }
}
