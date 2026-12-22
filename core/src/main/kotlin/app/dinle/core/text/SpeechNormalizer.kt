package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage

/**
 * Display text → `speakText` (§3.2). Language-level and engine-agnostic: both engines get the same string,
 * so switching engines never changes what is said. Never touches display text or offsets. v1.4.1: Roman numerals in
 * headings and Turkish ordinals are spoken as numbers ([RomanNumerals]).
 *
 * This runs on every sentence of a chapter when it is loaded, and most sentences hold nothing to change. So each regex
 * sits behind a cheap gate: a plain scan for a character or word without which it cannot match. A gate may let too much
 * through, never too little, so the output is exactly that of the regexes alone (SpeechNormalizerEquivalenceTest).
 */
object SpeechNormalizer {
    private val doubleQuotes = Regex("[“”„«»″]")
    private val singleQuotes = Regex("[‘’‚′]")
    private val noteMarker = Regex("\\[\\d+]")
    private val dash = Regex("\\s*[—–]\\s*")
    private val leadingCommas = Regex("^[,\\s]+")
    private val doubleComma = Regex(",\\s*,")
    private val whitespaceRun = Regex("\\s+")

    // Not for EN and TR, whose speakText stays byte-identical (LanguageProfile.foldsExtraMarks): the inverted marks
    // carry no sound, and the single guillemets join the other single quotes.
    private val invertedMarks = Regex("[¿¡]")
    private val singleGuillemets = Regex("[‹›]")

    // Spelling, not sound: espeak splits a word at U+200D, and the Supertonic model reads either as an unknown sign.
    private val joiners = Regex("[\\u200C\\u200D]")

    // "قال، — ثم خرج": the dash behind an Arabic comma became a second one.
    private val arabicThenPlainComma = Regex("،\\s*,")

    private class Expansion(val written: String, val regex: Regex, val spoken: String, val keepsPeriod: Boolean)

    private val patterns: Map<BookLanguage, List<Expansion>> =
        BookLanguage.entries.associateWith { language -> compile(language) }

    fun normalize(text: String, language: BookLanguage): String {
        val profile = LanguageProfile.of(language)
        var s = if (profile.arabicScript) ArabicText.forSpeech(text) else text
        if (s.hasAny("“”„«»″")) s = s.replace(doubleQuotes, "\"")
        if (s.hasAny("‘’‚′")) s = s.replace(singleQuotes, "'")
        if ('[' in s) s = s.replace(noteMarker, "")
        if (profile.foldsExtraMarks) {
            if (s.hasAny("¿¡")) s = s.replace(invertedMarks, "")
            if (s.hasAny("‹›")) s = s.replace(singleGuillemets, "'")
        }
        if (profile.devanagari) s = s.replace(joiners, "")
        // v1.4.1 §2.4: before abbreviations ("Vol." keeps its dot) and Turkish numbers ("IV. Murat" → "4. Murat" →
        // "dördüncü Murat").
        if (mayHoldNumeral(s)) s = RomanNumerals.normalize(s, language)
        for (e in patterns.getValue(language)) {
            if (e.written !in s) continue
            s = e.regex.replace(s) { m ->
                // "etc." at the end also ends the sentence: keep its period for prosody. Titles (Dr., Prof.)
                // precede a name, so a trailing one is a fragment ("Doç. Dr." → "Doçent Doktor").
                if (e.keepsPeriod && m.range.last == s.lastIndex) "${e.spoken}." else e.spoken
            }
        }
        // Every language's own number spelling starts from a digit.
        if (s.any(Char::isDigit)) s = profile.spellNumbers(s)
        if (s.hasAny("—–")) s = s.replace(dash, ", ")
        if (s.isNotEmpty() && (s[0] == ',' || isSpace(s[0]))) s = s.replace(leadingCommas, "")
        if (s.indexOf(',') != s.lastIndexOf(',')) s = s.replace(doubleComma, ",")
        s = s.replace("…", "...")
        if (profile.arabicScript) s = s.replace(arabicThenPlainComma, "،")
        if (hasSpaceToFold(s)) s = s.replace(whitespaceRun, " ")
        return s.trim()
    }

    /** Whether one of [marks], none of them ASCII, is in this text. */
    private fun String.hasAny(marks: String): Boolean = any { it > '\u007F' && it in marks }

    /** At least what `\s` matches, both on the JVM (ASCII only) and on Android (ICU, all of Unicode). */
    private fun isSpace(c: Char): Boolean = c.isWhitespace() || c == '\u0085'

    /** Anything but single plain spaces. */
    private fun hasSpaceToFold(s: String): Boolean =
        s.indices.any { i -> if (s[i] == ' ') i > 0 && s[i - 1] == ' ' else isSpace(s[i]) }

    /** Both rules of [RomanNumerals] need a run of IVXLC with no letter or digit against either end. */
    private fun mayHoldNumeral(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            if (s[i] !in NUMERAL) {
                i++
                continue
            }
            val start = i
            while (i < s.length && s[i] in NUMERAL) i++
            if ((start == 0 || !s[start - 1].isLetterOrDigit()) && (i == s.length || !s[i].isLetterOrDigit())) return true
        }
        return false
    }

    /** Lowercase written forms are not titles; they also match capitalized at sentence start ("bkz." and "Bkz."). */
    private fun compile(language: BookLanguage): List<Expansion> =
        Abbreviations.expansions(language).flatMap { (written, spoken) ->
            val notTitle = written.first().isLowerCase()
            val forms = mutableListOf(written to spoken)
            if (notTitle) {
                forms += written.replaceFirstChar { it.titlecase(language.locale) } to
                    spoken.replaceFirstChar { it.titlecase(language.locale) }
            }
            forms.map { (w, sp) -> Expansion(w, Regex("(?<![\\p{L}\\p{N}.])" + Regex.escape(w)), sp, notTitle) }
        }

    private const val NUMERAL = "IVXLC"
}
