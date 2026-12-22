package app.dinle.core.text

import app.dinle.core.epub.XhtmlBlockExtractor
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.prosody.TrailingMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0 Wave B: Devanagari sentences and joiners, and the proof that no other language's text moves. */
class HindiTextTest {
    private val zwj = "\u200D"
    private val zwnj = "\u200C"
    private val others = BookLanguage.entries - BookLanguage.HI

    private fun pieces(text: String, language: BookLanguage = BookLanguage.HI): List<String> =
        Segmenter.split(text, language).map { text.substring(it.start, it.end) }

    @Test
    fun goldenCases() {
        val cases = Golden.segmentCases("segmenter_hi.txt")
        assertEquals(6, cases.size)
        for (case in cases) {
            val text = TextCleaner.clean(case.input.removePrefix("hi | "), BookLanguage.HI)
            assertEquals(case.input, case.expected, pieces(text))
        }
    }

    @Test
    fun aLongVerseStillRespectsTheSegmentBounds() {
        val long = "राम ने वन में बहुत समय बिताया और ".repeat(20).trim() + "।"
        assertTrue(pieces(long).all { it.length <= 240 })
    }

    // ---- joiners ----

    @Test
    fun aHindiBookKeepsTheJoinersOfItsConjuncts() {
        val text = "क्${zwj}या रक्${zwnj}षा"
        assertEquals(text, TextCleaner.clean(text, BookLanguage.HI))
        // Only behind a Devanagari character, once, and the other invisible characters still go.
        assertEquals("क्${zwj}या", TextCleaner.clean("$zwj\uFEFFक्$zwj${zwj}\u00ADया", BookLanguage.HI))
        assertEquals("ab क", TextCleaner.clean("a${zwj}b $zwnj\u200Bक", BookLanguage.HI))
        assertEquals("<br>", listOf("क्${zwj}या\nक्या"), XhtmlBlockExtractor.extract("<p>क्${zwj}या<br/>क्या</p>", BookLanguage.HI).map { it.text })
    }

    @Test
    fun speechNeverHearsAJoiner() {
        assertEquals("क्या रक्षा हुई।", SpeechNormalizer.normalize("क्${zwj}या रक्${zwnj}षा हुई।", BookLanguage.HI))
        val rule = PronunciationRule("क्या", "क्यों", caseSensitive = true, isBookScoped = false)
        val replacer = PronunciationReplacer(listOf(rule), BookLanguage.HI)
        assertEquals("क्यों हुआ।", replacer.speakText("क्${zwj}या हुआ।", "क्या हुआ।"))
        assertEquals("वह गया।", replacer.speakText("वह$zwnj गया।", "वह गया।"))
    }

    // ---- the other 21 languages ----

    /** The cleaner as it was up to v1.8.0 PR 8. Stored offsets of every installed book were taken in its output. */
    private fun cleanBefore(raw: String): String = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
        .replace(Regex("[\\u00AD\\u200B-\\u200D\\u2060\\uFEFF]"), "")
        .replace(Regex("[\\u00A0\\u202F\\t]"), " ").replace(Regex("\\s+"), " ").trim()

    @Test
    fun everyOtherLanguagesTextIsByteIdentical() {
        val files = listOf("segmenter_en.txt", "segmenter_tr.txt", "segmenter_es.txt", "segmenter_de.txt", "segmenter_wave_a.txt", "segmenter_wave_b.txt")
        val inputs = files.flatMap { Golden.segmentCases(it) }.map { it.input }
        val tricky = inputs.flatMap { listOf(it, it.replace("e", "e$zwj").replace(" ", " $zwnj"), "$it क्${zwj}षेत्र। रक्${zwnj}षा॥ $it") }
        assertEquals(21, others.size)
        assertEquals(58, inputs.size)
        for (raw in tricky) {
            assertEquals(cleanBefore(raw), TextCleaner.clean(raw))
            for (language in others) assertEquals("$language", cleanBefore(raw), TextCleaner.clean(raw, language))
        }
    }

    /** A Hindi quotation in any other book: no danda boundary, no caseless start. */
    @Test
    fun theDandaEndsASentenceInHindiBooksOnly() {
        val quoted = "धर्मक्षेत्रे कुरुक्षेत्रे समवेताः। मामकाः पाण्डवाश्चैव॥ किमकुर्वत सञ्जय? इति सर्वे वदन्ति"
        for (language in others) {
            if (language != BookLanguage.AR) assertEquals("$language", listOf(quoted), pieces(quoted, language))
            assertEquals("$language", false, LanguageProfile.of(language).devanagari)
        }
        assertEquals(4, pieces(quoted).size)
    }

    @Test
    fun theDandaIsAFullStopForTheRhythm() {
        val rules = LanguageProsodyRules.of(BookLanguage.HI)
        for (text in listOf("वह आया।", "वह आया ।", "“वह आया।”", "कथा समाप्त॥")) assertEquals(text, TrailingMark.PERIOD, rules.trailingMark(text))
        assertEquals(TrailingMark.QUESTION_OR_EXCLAMATION, rules.trailingMark("‘क्या?’"))
        assertTrue(rules.closesDialogue("“वह आया।”"))
    }
}
