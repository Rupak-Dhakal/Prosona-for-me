package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0 Wave A: quotes, abbreviations and ordinals of the 14 languages, and that they stay out of the older four. */
class SegmenterWaveATest {
    private fun pieces(text: String, language: BookLanguage): List<String> =
        Segmenter.split(text, language).map { text.substring(it.start, it.end) }

    @Test
    fun goldenCases() {
        val seen = mutableSetOf<BookLanguage>()
        for (case in Golden.segmentCases("segmenter_wave_a.txt")) {
            val (tag, input) = case.input.split(" | ", limit = 2)
            val language = BookLanguage.fromTag(tag) ?: error("bad language $tag")
            seen += language
            assertEquals("$tag: $input", case.expected, pieces(TextCleaner.clean(input), language))
        }
        assertEquals(BookLanguage.entries.drop(4).take(14).toSet(), seen)
    }

    @Test
    fun aSpacedGuillemetClosesOnlyInFrench() {
        val text = "« Viens avec moi ! » Il partit sans attendre."
        assertEquals(2, pieces(text, BookLanguage.FR).size)
        for (language in listOf(BookLanguage.EN, BookLanguage.TR, BookLanguage.ES)) {
            assertEquals("$language", 1, pieces(text, language).size)
        }
    }

    @Test
    fun frenchClosersMayStackAndEndTheBlock() {
        assertEquals(
            listOf("« Il a crié : « Partez d'ici ! » »", "Personne ne bougea."),
            pieces("« Il a crié : « Partez d'ici ! » » Personne ne bougea.", BookLanguage.FR),
        )
        assertEquals(listOf("« Viens avec moi ! »"), pieces("« Viens avec moi ! »", BookLanguage.FR))
        assertEquals(listOf("Il est parti !", "« Reviens vite ! »"), pieces("Il est parti ! « Reviens vite ! »", BookLanguage.FR))
    }

    /** A segment and the gap to the next one always cover the text in order, whatever the marks. */
    @Test
    fun segmentsStayInOrderAndLoseOnlySpaces() {
        for (case in Golden.segmentCases("segmenter_wave_a.txt")) {
            val (tag, input) = case.input.split(" | ", limit = 2)
            val text = TextCleaner.clean(input)
            val spans = Segmenter.split(text, BookLanguage.fromTag(tag)!!)
            assertEquals(text, spans.joinToString(" ") { text.substring(it.start, it.end) })
        }
    }
}
