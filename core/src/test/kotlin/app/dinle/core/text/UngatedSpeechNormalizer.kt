package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage

/**
 * TEST ONLY: [SpeechNormalizer] as it was before its gates (v1.8.0), word for word. [SpeechNormalizerEquivalenceTest]
 * holds the gated one to it; change both when a rule changes.
 *
 * Display text → `speakText` (§3.2). Language-level and engine-agnostic: both engines get the same string,
 * so switching engines never changes what is said. Never touches display text or offsets. v1.4.1: Roman numerals in
 * headings and Turkish ordinals are spoken as numbers ([RomanNumerals]).
 */
internal object UngatedSpeechNormalizer {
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

    private class Expansion(val regex: Regex, val spoken: String, val keepsPeriod: Boolean)

    private val patterns: Map<BookLanguage, List<Expansion>> =
        BookLanguage.entries.associateWith { language -> compile(language) }

    fun normalize(text: String, language: BookLanguage): String {
        val profile = LanguageProfile.of(language)
        val source = if (profile.arabicScript) ArabicText.forSpeech(text) else text
        var s = source.replace(doubleQuotes, "\"")
            .replace(singleQuotes, "'")
            .replace(noteMarker, "")
        if (profile.foldsExtraMarks) {
            s = s.replace(invertedMarks, "").replace(singleGuillemets, "'")
        }
        if (profile.devanagari) s = s.replace(joiners, "")
        // v1.4.1 §2.4: before abbreviations ("Vol." keeps its dot) and Turkish numbers ("IV. Murat" → "4. Murat" →
        // "dördüncü Murat").
        s = RomanNumerals.normalize(s, language)
        for (e in patterns.getValue(language)) {
            s = e.regex.replace(s) { m ->
                // "etc." at the end also ends the sentence: keep its period for prosody. Titles (Dr., Prof.)
                // precede a name, so a trailing one is a fragment ("Doç. Dr." → "Doçent Doktor").
                if (e.keepsPeriod && m.range.last == s.lastIndex) "${e.spoken}." else e.spoken
            }
        }
        s = profile.spellNumbers(s)
            .replace(dash, ", ")
            .replace(leadingCommas, "")
            .replace(doubleComma, ",")
            .replace("…", "...")
        if (profile.arabicScript) s = s.replace(arabicThenPlainComma, "،")
        return s.replace(whitespaceRun, " ").trim()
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
            forms.map { (w, sp) -> Expansion(Regex("(?<![\\p{L}\\p{N}.])" + Regex.escape(w)), sp, notTitle) }
        }
}
