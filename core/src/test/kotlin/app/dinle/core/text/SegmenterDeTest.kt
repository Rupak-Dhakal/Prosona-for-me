package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class SegmenterDeTest {
    private fun pieces(text: String, language: BookLanguage): List<String> =
        Segmenter.split(text, language).map { text.substring(it.start, it.end) }

    @Test
    fun goldenCases() = assertGoldenSegments("segmenter_de.txt", BookLanguage.DE)

    @Test
    fun germanClosingQuotesAreScopedToGerman() {
        val text = "„Komm herein.“ Er öffnete die Tür."
        assertEquals(2, pieces(text, BookLanguage.DE).size)
        // In English “ opens a quote, so it is no closer there and the v1 segments stay as they were.
        assertEquals(1, pieces(text, BookLanguage.EN).size)
        assertEquals(1, pieces(text, BookLanguage.TR).size)
    }

    @Test
    fun ordinalRuleStaysTurkishForLongNumbers() {
        assertEquals(1, pieces("Bu 1990. Kitap bence çok daha iyiydi.", BookLanguage.TR).size)
        assertEquals(2, pieces("Das war 1990. Dann kam die Wende.", BookLanguage.DE).size)
    }
}
