package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class SegmenterEsTest {
    private fun pieces(text: String, language: BookLanguage): List<String> =
        Segmenter.split(text, language).map { text.substring(it.start, it.end) }

    @Test
    fun goldenCases() = assertGoldenSegments("segmenter_es.txt", BookLanguage.ES)

    @Test
    fun invertedMarksStartSentencesOnlyInSpanish() {
        val text = "Llegamos tarde. ¿Qué hora era?"
        assertEquals(2, pieces(text, BookLanguage.ES).size)
        // EN keeps its v1 rules: ¿ is no sentence start there, so the segments of existing books never move.
        assertEquals(1, pieces(text, BookLanguage.EN).size)
    }
}
