package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/** The gates in [SpeechNormalizer] only save time: in every book language the output is that of the regexes alone. */
class SpeechNormalizerEquivalenceTest {
    private fun assertSame(text: String, language: BookLanguage) =
        assertEquals("$language [$text]", UngatedSpeechNormalizer.normalize(text, language), SpeechNormalizer.normalize(text, language))

    /** Every written form the language has a rule for, in the places and spellings a sentence can hold it. */
    private fun abbreviations(language: BookLanguage): List<String> = Abbreviations.expansions(language).keys.toList()

    @Test
    fun edgeCases() {
        for (language in BookLanguage.entries) for (text in EDGE_CASES) assertSame(text, language)
    }

    @Test
    fun abbreviationsAtTheStartInTheMiddleAtTheEndAndInsideAWord() {
        for (language in BookLanguage.entries) for (written in abbreviations(language)) {
            val spellings = listOf(written, written.uppercase(), written.lowercase(), written.replaceFirstChar { it.titlecase(language.locale) })
            for (w in spellings) {
                for (text in listOf(w, "$w Ada 3.", "a $w b", "a b $w", "x$w", ".$w", "“$w”", "3$w", "$w$w", "a\u00A0$w")) assertSame(text, language)
            }
        }
    }

    @Test
    fun everyKeywordBeforeARomanNumeral() {
        for (language in BookLanguage.entries) {
            val own = LanguageProfile.of(language).romanKeywords + listOf("Act", "Chapter", "Bölüm", "Kısım", "Kitap")
            for (keyword in own) for (numeral in listOf("I", "IV", "XL", "C", "L", "IIII", "Iv", "XIIa", "I'm", "IX'uncu", "V.")) {
                for (k in listOf(keyword, keyword.uppercase(language.locale), keyword.lowercase())) {
                    for (text in listOf("$k $numeral", "$k\u00A0$numeral: son", "($k $numeral)", "$k $numeral, $numeral. Ada")) assertSame(text, language)
                }
            }
        }
    }

    @Test
    fun generatedSentences() {
        val random = Random(11) // fixed: a failure is the same on every run
        for (language in BookLanguage.entries) {
            val atoms = ATOMS + abbreviations(language)
            repeat(3_000) {
                val text = buildString {
                    repeat(1 + random.nextInt(9)) {
                        append(atoms[random.nextInt(atoms.size)])
                        if (random.nextInt(3) > 0) append(' ')
                    }
                }
                assertSame(text, language)
            }
        }
    }

    private companion object {
        val EDGE_CASES = listOf(
            "", " ", "\u00A0", ",", " , ,", ",,", ", ,a", "\u2003, a", "a ,\u00A0, b", "a  b", "a\tb", "a\nb", " a ", "a\u0085b", "\u0085,a",
            "“a” „b“ «c» 5″", "‘a’ ‚b‘ 5′", "‹a›", "¿Qué? ¡Sí!", "[1]", "[12] a [x]", "[", "a — b", "—", "a—b–c", "— a —", "— , a", "…", "a……", "a… …",
            "I", "I am", "So did I.", "I. Bölüm", "IV. Murat", "A. I. x", "(XIV)", "MIX", "CIVIL", "VIP", "éI", "I\u0301", "II²", "²II x", "𝒳I", "I𝒳",
            "1", "١٢٣", "९", "1914'te", "%50", "3,5", "12.500", "14:30", "3. kez", "1.º", "2.ª", "x²", "½",
            "क्\u200Dया", "a\u200Cb", "كتابٌ ـ ، — ثم", "،, ،", "5 كم", "٥ كم", "\uD835", "a\uDCB3",
        )
        val ATOMS = EDGE_CASES.filter { it.isNotEmpty() } + listOf(
            ".", "!", "'", "-", "(", ")", "\"", "Act", "ACT", "Chapter", "KISIM", "Kapitel", "Capítulo", "XII", "C", "L.", "word", "Dr", "elma",
            "Straße", "İstanbul", "ışık", "كتاب", "Київ", "đêm", "e\u0301",
        )
    }
}
