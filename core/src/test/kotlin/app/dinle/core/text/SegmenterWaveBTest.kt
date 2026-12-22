package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0 Wave B: Cyrillic sentence starts, guillemets, dash dialogue and abbreviations. */
class SegmenterWaveBTest {
    @Test
    fun goldenCases() {
        val seen = mutableSetOf<BookLanguage>()
        for (case in Golden.segmentCases("segmenter_wave_b.txt")) {
            val (tag, input) = case.input.split(" | ", limit = 2)
            val language = BookLanguage.fromTag(tag) ?: error("bad language $tag")
            seen += language
            val text = TextCleaner.clean(input)
            val pieces = Segmenter.split(text, language).map { text.substring(it.start, it.end) }
            assertEquals("$tag: $input", case.expected, pieces)
            assertEquals(text, pieces.joinToString(" "))
        }
        assertEquals(setOf(BookLanguage.UK, BookLanguage.RU), seen)
    }

    @Test
    fun speechTextKeepsCyrillicAndPlainQuotes() {
        assertEquals(
            "\"Ты идёшь?\", спросила она, и \"ё\" осталась.",
            SpeechNormalizer.normalize("«Ты идёшь?» — спросила она, и „ё“ осталась.", BookLanguage.RU),
        )
        assertEquals("Їхній ґанок, п'ять сходинок...", SpeechNormalizer.normalize("Їхній ґанок — п’ять сходинок…", BookLanguage.UK))
    }
}
