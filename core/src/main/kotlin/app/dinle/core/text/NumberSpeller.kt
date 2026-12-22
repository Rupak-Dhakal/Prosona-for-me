package app.dinle.core.text

import app.dinle.core.model.BookLanguage

/**
 * The numbers of a sentence in words, for a voice that cannot read digits: Supertonic in every language but English, and
 * a Piper voice trained on letters. The engines ask for it on the way into the model; `speakText` keeps the digits,
 * because espeak-ng reads them itself.
 */
object NumberSpeller {
    private class Style(val percent: String, val point: String, val groups: String)

    private val anyDigit = Regex("[0-9०-९٠-٩۰-۹]")

    private const val D = "[0-9०-९]"
    private const val SPACES = " \\u00A0\\u202F\\u2009"
    private val percentBefore = Regex("%\\s?($D+(?:[.,]$D+)*)")
    private val percentAfter = Regex("(?<=$D)\\s?%")
    private val clock = Regex("(?<!$D|:)($D{1,2}):($D{2})(?!$D|:)")
    private val date = Regex("(?<!$D|[./])($D{1,2})[./]($D{1,2})[./]($D{4}|$D{2})(?!$D|/)")
    private val slash = Regex("(?<=$D)/(?=$D)")
    private val range = Regex("(?<!$D|-)($D{1,4})-($D{1,4})(?!$D|-)")
    private val ordinalDot = Regex("(?<=$D)\\.(?=\\s+\\p{Ll})")
    private val number = Regex("(?<!$D[.,])($D+)[.,]($D+)(?![.,]?$D)|($D+)")
    private val nextWord = Regex("\\s(\\p{L}+)")

    private val groupedInHundreds = Regex("(?<!$D|$D[.,])$D{1,3}(?:,$D{2})*,$D{3}(?!,?$D)") // Hindi: 1,00,000
    private val grouped: Map<String, Regex> = listOf(".", SPACES, ".$SPACES")
        .associateWith { Regex("(?<!$D|$D[.,])[0-9]{1,3}(?:[$it][0-9]{3})+(?![0-9])") }

    private val dottedOrdinals = setOf(
        BookLanguage.DE, BookLanguage.DA, BookLanguage.FI, BookLanguage.PL, BookLanguage.CS, BookLanguage.HU, BookLanguage.HR,
    )

    /** "1 and 2" counts nothing: the word behind the number is no noun. */
    private val conjunctions = setOf("y", "o", "u", "a", "e", "und", "oder", "bis", "és", "vagy")

    private fun style(language: BookLanguage): Style = when (language) {
        BookLanguage.ES -> Style("por ciento", "coma", ".$SPACES")
        BookLanguage.DE -> Style("Prozent", "Komma", ".$SPACES")
        BookLanguage.FR -> Style("pour cent", "virgule", ".$SPACES")
        BookLanguage.PT -> Style("por cento", "vírgula", ".$SPACES")
        BookLanguage.ID -> Style("persen", "koma", ".")
        BookLanguage.VI -> Style("phần trăm", "phẩy", ".")
        BookLanguage.SV -> Style("procent", "komma", ".$SPACES")
        BookLanguage.DA -> Style("procent", "komma", ".$SPACES")
        BookLanguage.FI -> Style("prosenttia", "pilkku", ".$SPACES")
        BookLanguage.IT -> Style("per cento", "virgola", ".$SPACES")
        BookLanguage.NL -> Style("procent", "komma", ".$SPACES")
        BookLanguage.PL -> Style("procent", "przecinek", ".$SPACES")
        BookLanguage.CS -> Style("procent", "celá", ".$SPACES")
        BookLanguage.HU -> Style("százalék", "egész", ".$SPACES")
        BookLanguage.HR -> Style("posto", "zarez", ".$SPACES")
        BookLanguage.RO -> Style("la sută", "virgulă", ".$SPACES")
        BookLanguage.UK -> Style("відсотків", "кома", ".$SPACES")
        BookLanguage.RU -> Style("процентов", "запятая", ".$SPACES")
        BookLanguage.HI -> Style("प्रतिशत", "दशमलव", "")
        BookLanguage.EN, BookLanguage.TR, BookLanguage.AR -> error("$language has no style")
    }

    /** [text] with its numbers in words. Text without a digit, and English, is returned as it is. */
    fun spell(text: String, language: BookLanguage): String {
        if (!anyDigit.containsMatchIn(text)) return text
        if (language == BookLanguage.AR) return ArabicNumbers.spell(text)
        val words = NumberWordRules.of(language) ?: return text
        val style = style(language)
        val hindi = language == BookLanguage.HI
        var s = OrdinalNumbers.spell(date.replace(text, "$1 $2 $3"), language, words)
        s = (if (hindi) groupedInHundreds else grouped.getValue(style.groups)).replace(s) { m -> m.value.filter(Char::isDigit) }
            .replace(percentBefore) { m -> "${m.groupValues[1]} ${style.percent}" }
            .replace(percentAfter, " ${style.percent}")
            .replace(clock, "$1 $2")
            .replace(slash, " ")
            .replace(range, "$1, $2")
        if (language in dottedOrdinals) s = s.replace(ordinalDot, "")
        val prepared = s
        val spelled = number.replace(prepared) { m ->
            val (whole, fraction, plain) = m.destructured
            val next = nextWord.matchAt(prepared, m.range.last + 1)?.groupValues?.get(1)
            val spoken = when {
                plain.isEmpty() -> "${say(whole, words)} ${style.point} ${fraction(fraction, words)}"
                plain.length < 4 && next != null && next !in conjunctions -> agreeing(say(plain, words, beforeNoun = true), next, language)
                else -> say(plain, words)
            }
            // A letter that touches the number is a word of its own ("MP3", "5km").
            val lead = if (prepared.getOrNull(m.range.first - 1)?.isLetter() == true) " " else ""
            lead + spoken + if (prepared.getOrNull(m.range.last + 1)?.isLetter() == true) " " else ""
        }
        return if (language == BookLanguage.HU || language == BookLanguage.RO) joinSuffixes(prepared, spelled, language) else spelled
    }

    private val masculineInA = Regex("días?|dias?|mapas?|planetas?|\\p{L}*[eao]mas?")

    /** "trescientas sillas", "duas casas": Spanish and Portuguese numbers follow a noun that shows its gender. */
    private fun agreeing(words: String, noun: String, language: BookLanguage): String {
        if (language != BookLanguage.ES && language != BookLanguage.PT) return words
        if (!Regex("\\p{L}+as?").matches(noun) || masculineInA.matches(noun)) return words
        return words.replace(Regex("entos(?!\\p{L})"), "entas").replace(Regex("(?<!\\p{L})dois$"), "duas")
            .replace(Regex("(?<!\\p{L})um$"), "uma").replace(Regex("(?<!\\p{L})un$"), "una").replace(Regex("veintiún$"), "veintiuna")
    }

    // "1923-ban" → "huszonháromban", "al 3-lea" → "al treilea": the hyphen only stands between a figure and its ending.
    private val suffixed = Regex("$D-(\\p{Ll}+)")
    private val romanianEndings = mapOf(
        "doi-a" to "doua", "patru-a" to "patra", "cinci-a" to "cincea", "opt-lea" to "optulea", "nouă-a" to "noua",
    )

    private fun joinSuffixes(prepared: String, spelled: String, language: BookLanguage): String =
        suffixed.findAll(prepared).map { it.groupValues[1] }.distinct().fold(spelled) { s, ending ->
            Regex("(\\p{L}+)-${Regex.escape(ending)}(?!\\p{L})").replace(s) { m ->
                romanianEndings[m.value].takeIf { language == BookLanguage.RO } ?: (m.groupValues[1] + ending)
            }
        }

    /** A leading zero, or more digits than a quantity has, is read digit by digit. */
    private fun say(digits: String, words: NumberWords, beforeNoun: Boolean = false): String {
        val values = digits.map { Character.digit(it, 10).toLong() }
        if (values.size > 12 || (values.size > 1 && values[0] == 0L)) return values.joinToString(" ") { words.cardinal(it) }
        return words.cardinal(values.fold(0L) { n, d -> n * 10 + d }, beforeNoun)
    }

    private fun fraction(digits: String, words: NumberWords): String =
        if (digits.length <= 2) say(digits, words) else digits.map { say(it.toString(), words) }.joinToString(" ")
}
