package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechNormalizerEsDeTest {
    @Test
    fun goldenRows() {
        for ((lang, input, expected) in Golden.rows("normalizer_es_de.txt")) {
            val language = BookLanguage.fromTag(lang) ?: error("bad language $lang")
            assertEquals("normalize($lang): $input", expected, SpeechNormalizer.normalize(input, language))
        }
    }

    @Test
    fun spanishAndGermanRulesLeaveEnglishAndTurkishAlone() {
        // The inverted marks, Spanish ordinals and ES/DE keywords apply only to ES and DE books.
        assertEquals("¿Qué? el 1.º", SpeechNormalizer.normalize("¿Qué? el 1.º", BookLanguage.EN))
        assertEquals("¿Qué? ¡Ya!", SpeechNormalizer.normalize("¿Qué? ¡Ya!", BookLanguage.TR))
        assertEquals("Kapitel III", SpeechNormalizer.normalize("Kapitel III", BookLanguage.EN))
        assertEquals("Capítulo IV", SpeechNormalizer.normalize("Capítulo IV", BookLanguage.TR))
        assertEquals("z. B. usw.", SpeechNormalizer.normalize("z. B. usw.", BookLanguage.EN))
    }

    @Test
    fun spanishOrdinalsNeedTheIndicator() {
        assertEquals("2a 3er 1.o", SpanishOrdinals.normalize("2a 3er 1.o"))
        assertEquals("el 2.er día", SpanishOrdinals.normalize("el 2.er día")) // only primer/tercer shorten
        assertEquals("décima", SpanishOrdinals.normalize("10.ª"))
        assertEquals("vigésimo", SpanishOrdinals.normalize("20.º"))
        assertEquals("1,5.º", SpanishOrdinals.normalize("1,5.º"))
    }
}
