package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import java.util.Locale

/**
 * v1.4.1 §2: Roman numerals the voice should say as numbers ("ACT I, Scene I" → "Act 1, Scene 1"; Turkish "IV. Murat"
 * → "4. Murat"). Only `speakText` changes: display text and every offset stay as they are, so this is not a
 * `TEXT_PIPELINE_VERSION` change. Called from [SpeechNormalizer] before abbreviations and Turkish numbers, so a
 * produced "4." still becomes "dördüncü".
 *
 * A lone `I` is also the English pronoun and `C`, `L` are also letters, so beyond the strict parser each rule carries
 * guards (spec §2.2, §2.3); a numeral that is not converted is left exactly as written.
 */
internal object RomanNumerals {
    /** Standard subtractive form, 1..399: no `IIII`, `VX`, `IC`, `D`, `M`. Matches the empty string: checked apart. */
    private val strict = Regex("C{0,3}(?:XC|XL|L?X{0,3})(?:IX|IV|V?I{0,3})")

    private val englishKeywords = listOf(
        "Act", "Scene", "Part", "Book", "Chapter", "Volume", "Vol.", "Section", "Canto", "Verse", "Article", "Episode",
        "Phase", "Stage", "Stave", "Tome",
    )
    private val turkishKeywords = listOf("Perde", "Sahne", "Bölüm", "Kısım", "Kitap", "Cilt", "Fasıl", "Madde", "Kanto")
    val spanishKeywords: List<String> = listOf(
        "Acto", "Escena", "Parte", "Libro", "Capítulo", "Volumen", "Tomo", "Sección", "Artículo", "Episodio", "Jornada",
    )
    val germanKeywords: List<String> = listOf(
        "Akt", "Aufzug", "Szene", "Auftritt", "Teil", "Buch", "Kapitel", "Band", "Abschnitt", "Artikel", "Gesang",
    )

    /** The keywords after which a single-letter `C` (100) or `L` (50) is a number, not a letter ("CHAPTER C."). */
    private val hundredsKeywords = listOf("Chapter", "Bölüm", "Capítulo", "Kapitel")

    private const val SPACE = "[\\s\\u00A0]"

    /**
     * Rule A. The keyword is case-insensitive with Unicode case (so `KISIM` matches `Kısım` and `KİTAP` `Kitap`); the
     * numeral is case-sensitive. Longest keyword first, so `Volume` wins over `Vol.`. The right boundary is the end,
     * whitespace or closing punctuation; an apostrophe only when no letter follows it (`I'm` is a pronoun).
     */
    private fun structuralRegex(keywordList: List<String>): Regex {
        val keywords = keywordList.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        return Regex("(?<![\\p{L}\\p{N}])((?iu:$keywords))$SPACE+([IVXLC]+)(?=\\z|[\\s\\u00A0,.:;\\-—–)\\]\"]|'(?!\\p{L}))")
    }

    /**
     * EN and TR books keep the exact v1.4.1 keyword set; other languages add their own keywords to it. Lazy, because the
     * profiles read the keyword lists above while this object may still be starting; one regex per distinct list.
     */
    private val structural: Map<List<String>, Regex> by lazy {
        BookLanguage.entries.map { LanguageProfile.of(it).romanKeywords }.distinct()
            .associateWith { structuralRegex(englishKeywords + turkishKeywords + it) }
    }

    private fun structuralFor(language: BookLanguage): Regex = structural.getValue(LanguageProfile.of(language).romanKeywords)

    /** Rule B (Turkish): a numeral with an ordinal dot before a word, not glued to a letter, digit or dot before it. */
    private val turkishOrdinal = Regex("(?<![\\p{L}\\p{N}.])([IVXLC]+)\\.(?=$SPACE+\\p{L})")

    private val turkish: Locale = BookLanguage.TR.locale

    /** The value of an all-uppercase, strictly formed numeral in 1..399; null for anything else. */
    fun value(token: String): Int? {
        if (token.isEmpty() || !strict.matches(token)) return null
        var total = 0
        var i = 0
        while (i < token.length) {
            val here = digit(token[i])
            val next = if (i + 1 < token.length) digit(token[i + 1]) else 0
            if (here < next) {
                total += next - here
                i += 2
            } else {
                total += here
                i++
            }
        }
        return total.takeIf { it in 1..399 }
    }

    /** Both rules, A then B (B only for Turkish books). */
    fun normalize(text: String, language: BookLanguage): String {
        var s = replaceStructural(text, language)
        if (language == BookLanguage.TR) s = replaceTurkishOrdinals(s)
        return s
    }

    private fun replaceStructural(text: String, language: BookLanguage): String = structuralFor(language).replace(text) { m ->
        val keyword = m.groupValues[1]
        val numeral = m.groupValues[2]
        val n = value(numeral) ?: return@replace m.value
        if ((numeral == "C" || numeral == "L") && hundredsKeywords.none { it.equals(keyword, ignoreCase = true) }) {
            return@replace m.value
        }
        // "the book I read", "Book I bought it": the English pronoun, not a heading.
        if (language == BookLanguage.EN && numeral == "I" &&
            (keyword.first().isLowerCase() || nextWordStartsLowercase(text, m.range.last + 1))
        ) {
            return@replace m.value
        }
        "${spokenKeyword(keyword)} $n"
    }

    private fun replaceTurkishOrdinals(text: String): String = turkishOrdinal.replace(text) { m ->
        val numeral = m.groupValues[1]
        val n = value(numeral) ?: return@replace m.value
        // "L. Frank Baum", "C. S. Lewis": a single C or L with a dot is an initial far more often than an ordinal.
        if (numeral == "C" || numeral == "L") return@replace m.value
        // "A. I. teknolojisi", "V. S. Naipaul": part of a run of initials.
        if (followsInitial(text, m.range.first) || precedesInitial(text, m.range.last + 1)) return@replace m.value
        "$n."
    }

    /**
     * `ACT` → `Act`, `BÖLÜM` → `Bölüm`: an all-caps keyword of three letters or more is spoken in title case, so no
     * engine spells it out. Turkish keywords always fold with the Turkish locale (`KISIM` → `Kısım`). An abbreviation
     * (`VOL.`) and any other casing stay as written.
     */
    private fun spokenKeyword(keyword: String): String {
        val letters = keyword.filter { it.isLetter() }
        val allCaps = letters.length >= 3 && letters.all { it.isUpperCase() }
        if (!allCaps || keyword.endsWith('.')) return keyword
        val locale = if (turkishKeywords.any { it.equals(keyword, ignoreCase = true) }) turkish else Locale.ROOT
        return keyword.first() + keyword.substring(1).lowercase(locale)
    }

    /** Whether, after whitespace at [from], the next word starts with a lowercase letter ("Book I bought"). */
    private fun nextWordStartsLowercase(text: String, from: Int): Boolean {
        if (from >= text.length || !isSpace(text[from])) return false
        var i = from
        while (i < text.length && isSpace(text[i])) i++
        return i < text.length && text[i].isLetter() && text[i].isLowerCase()
    }

    /** Whether the text before [start] ends with a single-letter initial and its dot ("A. " before "I."). */
    private fun followsInitial(text: String, start: Int): Boolean {
        var i = start - 1
        while (i >= 0 && isSpace(text[i])) i--
        if (i < 1 || text[i] != '.' || !text[i - 1].isLetter()) return false
        // "M.Ö. IV. yüzyıl" is an abbreviation before the numeral, not an initial: the letter must stand alone.
        return i - 2 < 0 || (!text[i - 2].isLetter() && text[i - 2] != '.')
    }

    /** Whether, after whitespace at [from], the next token is a single-letter initial ("S." after "V. "). */
    private fun precedesInitial(text: String, from: Int): Boolean {
        var i = from
        while (i < text.length && isSpace(text[i])) i++
        return i + 1 < text.length && text[i].isLetter() && text[i + 1] == '.' &&
            (i + 2 >= text.length || !text[i + 2].isLetter())
    }

    private fun isSpace(c: Char): Boolean = c.isWhitespace() || c == ' '

    private fun digit(c: Char): Int = when (c) {
        'I' -> 1
        'V' -> 5
        'X' -> 10
        'L' -> 50
        'C' -> 100
        else -> 0
    }
}
