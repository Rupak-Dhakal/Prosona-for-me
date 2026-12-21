package app.dinle.core.prosody

import app.dinle.core.model.BookLanguage

/**
 * v1.7.1: where a long sentence takes a breath at a comma. Pure, stateless and engine-independent.
 *
 * It reads DISPLAY text only, never speakText: SpeechNormalizer turns an aside dash ("— built long before the war —")
 * into commas and spells "3,5" out, so commas in speakText are not the author's. The result only cuts the text handed to
 * synthesis into clauses; segments, offsets and the page never change.
 *
 * A comma is a breath only when all of these hold, scanning left to right against the remaining text:
 * - it is followed by whitespace (after any closing quote), and is not between two digits ("1,000", "3,5");
 * - both the clause it closes and everything after it have at least [MIN_WORDS] words and [MIN_CHARS] characters;
 * - inside quotes or brackets, both sides within them clear the same floor (so "yes, sir" or "(who, as…)" stay whole);
 * - it is not part of a short list: no item under [MIN_WORDS] words between two commas next to it, and no one- or
 *   two-word item before "and/or" ("ve/veya") right after it ("elma, armut ve muz"), unless a clause opener follows;
 * - fewer than [MAX_SPLITS] breaths were already taken, so a run-on sentence costs at most four engine calls.
 *
 * A clause keeps its comma: synthesis reads "And then it started," rather than a bare fragment, so neither engine is
 * handed what looks like a finished sentence.
 */
object CommaBreathPlanner {
    const val MIN_WORDS: Int = 4
    const val MIN_CHARS: Int = 20
    const val MAX_SPLITS: Int = 3

    /** At most this many words of a list item before its conjunction ("cheese and", "birkaç kitap veya"). */
    private const val LIST_ITEM_MAX_WORDS = 2

    /** A clause as [start, end) in the display text it was planned on, trimmed of surrounding whitespace. */
    data class Clause(val start: Int, val end: Int) {
        fun text(display: String): String = display.substring(start, end)
    }

    /**
     * The clauses of [displayText]: one entry, the whole text from 0 to its length, when no comma qualifies (the
     * fast path); otherwise two to [MAX_SPLITS] + 1 trimmed clauses in order, each but the last ending on its comma
     * (and the quote mark that closes after it).
     */
    fun clauses(displayText: String, language: BookLanguage): List<Clause> {
        val whole = listOf(Clause(0, displayText.length))
        val first = displayText.indexOfFirst { !it.isWhitespace() }
        if (first < 0) return whole
        val last = displayText.indexOfLast { !it.isWhitespace() } + 1
        if (words(displayText, first, last) < 2 * MIN_WORDS) return whole
        val marks = QuoteMarks.of(language)
        val commas = clauseCommas(displayText, marks.closingQuotes)
        if (commas.isEmpty()) return whole

        val regions = Regions(displayText, marks.pairs)
        val vocabulary = Words.of(language)
        val cuts = ArrayList<Clause>(MAX_SPLITS + 1)
        var clauseStart = first
        for ((k, c) in commas.withIndex()) {
            if (cuts.size == MAX_SPLITS) break
            val leftEnd = afterClosers(displayText, c + 1, marks.closingQuotes)
            val rightStart = skipWhitespace(displayText, leftEnd)
            if (rightStart >= last) continue
            if (!fits(displayText, clauseStart, leftEnd) || !fits(displayText, rightStart, last)) continue
            // The quote mark after the comma belongs to the outer text, so a comma closing a quote is judged there.
            val region = regions.around(leftEnd - 1)
            if (region != null) {
                val localLeft = fits(displayText, maxOf(region.first, clauseStart), leftEnd)
                if (!localLeft || !fits(displayText, rightStart, minOf(region.last + 1, last))) continue
            }
            if (inShortList(displayText, commas, k, last, vocabulary)) continue
            cuts += Clause(clauseStart, leftEnd)
            clauseStart = rightStart
        }
        if (cuts.isEmpty()) return whole
        cuts += Clause(clauseStart, last)
        return cuts
    }

    /** The clause texts of [displayText]; the whole text, untrimmed, when it is read in one piece. */
    fun split(displayText: String, language: BookLanguage): List<String> =
        clauses(displayText, language).map { it.text(displayText) }

    /** Commas that can end a clause: whitespace after them (past a closing quote) and not inside a number. */
    private fun clauseCommas(text: String, closingQuotes: String): List<Int> {
        val out = ArrayList<Int>()
        for (i in text.indices) {
            if (text[i] != ',') continue
            if (text.getOrNull(i - 1)?.isDigit() == true && text.getOrNull(i + 1)?.isDigit() == true) continue
            val after = afterClosers(text, i + 1, closingQuotes)
            if (after < text.length && text[after].isWhitespace()) out += i
        }
        return out
    }

    /**
     * A list comma: the item before it sits between two commas and is short, the item after it does and is short, or
     * the text after it opens with a one- or two-word item and a list conjunction ("pears and", "kitap veya").
     */
    private fun inShortList(text: String, commas: List<Int>, k: Int, last: Int, vocabulary: Words): Boolean {
        val c = commas[k]
        val previous = commas.getOrNull(k - 1)
        val next = commas.getOrNull(k + 1)
        if (previous != null && words(text, previous + 1, c) < MIN_WORDS) return true
        if (next != null && words(text, c + 1, next) < MIN_WORDS) return true
        val after = tokens(text, c + 1, next ?: last).take(LIST_ITEM_MAX_WORDS + 1).map { vocabulary.key(it) }
        if (after.isEmpty() || after.first() in vocabulary.openers) return false
        return after.indexOfFirst { it in vocabulary.conjunctions } in 1..LIST_ITEM_MAX_WORDS
    }

    /** At least [MIN_WORDS] words and [MIN_CHARS] characters in [from, to), whitespace runs counted as one space. */
    private fun fits(text: String, from: Int, to: Int): Boolean =
        to > from && words(text, from, to) >= MIN_WORDS && readableLength(text, from, to) >= MIN_CHARS

    private fun readableLength(text: String, from: Int, to: Int): Int {
        var n = 0
        var pendingSpace = false
        for (i in from until to) {
            if (text[i].isWhitespace()) {
                pendingSpace = n > 0
            } else {
                if (pendingSpace) n++
                pendingSpace = false
                n++
            }
        }
        return n
    }

    /** Whitespace-separated tokens with a letter or digit in them: a lone dash or quote mark is no word. */
    private fun words(text: String, from: Int, to: Int): Int = tokens(text, from, to).size

    private fun tokens(text: String, from: Int, to: Int): List<String> {
        val out = ArrayList<String>()
        var i = from
        while (i < to) {
            while (i < to && text[i].isWhitespace()) i++
            val start = i
            while (i < to && !text[i].isWhitespace()) i++
            if (i > start && (start until i).any { text[it].isLetterOrDigit() }) out += text.substring(start, i)
        }
        return out
    }

    private fun afterClosers(text: String, from: Int, closingQuotes: String): Int {
        var i = from
        while (i < text.length && text[i] in closingQuotes) i++
        return i
    }

    private fun skipWhitespace(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private const val CLOSING_QUOTES = "\"”’'»›"

    /**
     * The quote marks a language closes with, and its quote and bracket pairs. EN, TR and ES share the v1.7.1 sets;
     * German also closes with `“ ‘ « ‹` and pairs `„…“` and `»…«` (and the Swiss `«…»`).
     */
    private class QuoteMarks(val closingQuotes: String, val pairs: Map<Char, Char>) {
        companion object {
            private val BASE = QuoteMarks(CLOSING_QUOTES, Regions.PAIRS)
            private val DE = QuoteMarks(
                CLOSING_QUOTES + "“‘«‹",
                mapOf('(' to ')', '[' to ']', '„' to '“', '»' to '«', '«' to '»', '“' to '”', '"' to '"'),
            )

            fun of(language: BookLanguage): QuoteMarks = when (language) {
                BookLanguage.EN, BookLanguage.TR, BookLanguage.ES -> BASE
                BookLanguage.DE -> DE
            }
        }
    }

    /** List conjunctions and clause openers per language; compared lowercase in the book's locale (Turkish I). */
    private class Words(val language: BookLanguage, val conjunctions: Set<String>, val openers: Set<String>) {
        fun key(token: String): String = token.trim { !it.isLetter() }.lowercase(language.locale)

        companion object {
            private val EN = Words(
                BookLanguage.EN,
                conjunctions = setOf("and", "or", "nor"),
                openers = setOf(
                    "but", "yet", "so", "because", "while", "when", "although", "though", "until", "since", "if",
                    "unless", "whereas",
                ),
            )
            private val TR = Words(
                BookLanguage.TR,
                conjunctions = setOf("ve", "veya", "ya", "yahut"),
                openers = setOf("ama", "fakat", "ancak", "lakin", "çünkü", "oysa", "halbuki", "eğer"),
            )

            private val ES = Words(
                BookLanguage.ES,
                conjunctions = setOf("y", "e", "o", "u", "ni"),
                openers = setOf("pero", "sino", "porque", "aunque", "mientras", "cuando", "si", "pues"),
            )
            private val DE = Words(
                BookLanguage.DE,
                conjunctions = setOf("und", "oder", "sowie"),
                openers = setOf(
                    "aber", "doch", "sondern", "denn", "weil", "obwohl", "wenn", "als", "dass", "während", "bis", "seit",
                    "falls", "ob",
                ),
            )

            fun of(language: BookLanguage): Words = when (language) {
                BookLanguage.EN -> EN
                BookLanguage.TR -> TR
                BookLanguage.ES -> ES
                BookLanguage.DE -> DE
            }
        }
    }

    /**
     * Quote and bracket pairs, matched once per call: () [] “” «» and straight double quotes by default. A closer pops
     * back to its own opener (an unclosed inner one ends there too); an opener never closed runs to the end of the
     * text. A mark that some open pair expects closes it first, so German `“` ends `„…“` and `«` ends `»…«`. Single
     * quotes are left out: ’ is also the apostrophe.
     */
    private class Regions(text: String, pairs: Map<Char, Char>) {
        /** Interiors as [first, last] index ranges, innermost found by the latest opener. */
        private val interiors = ArrayList<IntRange>()

        init {
            val stack = ArrayDeque<Pair<Char, Int>>() // (expected closer, opener index)
            for ((i, ch) in text.withIndex()) {
                val opens = pairs[ch]
                when {
                    stack.any { it.first == ch } -> close(stack, ch, i)
                    opens != null -> stack.addLast(opens to i)
                }
            }
            while (stack.isNotEmpty()) interiors += (stack.removeLast().second + 1) until text.length
        }

        private fun close(stack: ArrayDeque<Pair<Char, Int>>, closer: Char, at: Int) {
            if (stack.none { it.first == closer }) return
            while (true) {
                val (expected, opener) = stack.removeLast()
                interiors += (opener + 1) until at
                if (expected == closer) return
            }
        }

        /** The innermost interior holding [index], or null at the top level; a delimiter belongs to the outer text. */
        fun around(index: Int): IntRange? = interiors.filter { index in it }.maxByOrNull { it.first }

        companion object {
            val PAIRS: Map<Char, Char> = mapOf('(' to ')', '[' to ']', '“' to '”', '«' to '»', '"' to '"')
        }
    }
}
