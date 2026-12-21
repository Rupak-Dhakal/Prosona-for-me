package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import app.dinle.core.model.MAX_SEGMENT_CHARS
import app.dinle.core.model.MIN_SEGMENT_CHARS

/**
 * Splits one cleaned block into speech/highlight segments (§3.2). Pure Kotlin on purpose: ICU's
 * BreakIterator differs across Android versions, and segment offsets must be identical on every device and engine.
 */
object Segmenter {
    private const val TERMINATORS = ".!?…"
    private const val CLOSERS = "\"”’»)]"
    private const val OPENERS = "\"“«‘"
    private const val DASHES = "—–"
    private const val CLAUSE_MARKS = ";:,"
    private const val TOKEN_PREFIX = "\"“«‘'([{"

    /**
     * The quote and opener characters a language uses around sentence ends. EN and TR keep the v1 sets exactly, so
     * their segments never move. Spanish adds the inverted marks (`¿`, `¡`); German adds `„…“`, `‚…‘`, `»…«` and
     * `›…‹`, where `“` and `«` close a quote. ES and DE also read a dash followed by a lowercase word as narration
     * ("—¿Vienes? —preguntó."), not a new line of dialogue.
     */
    private class Marks(
        val closers: String,
        val openers: String,
        val tokenPrefix: String,
        val narrationDash: Boolean,
        /** A dot after a number of at most this many digits is an ordinal ("1. Dünya", "3. Oktober"); 0: never. */
        val ordinalDigits: Int,
    )

    private val enMarks = Marks(CLOSERS, OPENERS, TOKEN_PREFIX, narrationDash = false, ordinalDigits = 0)
    private val trMarks = Marks(CLOSERS, OPENERS, TOKEN_PREFIX, narrationDash = false, ordinalDigits = Int.MAX_VALUE)
    private val esMarks = Marks(
        CLOSERS + "›", OPENERS + "¿¡›", TOKEN_PREFIX + "¿¡›", narrationDash = true, ordinalDigits = 0,
    )
    // Two digits keep "am 3. Oktober" and "im 19. Jahrhundert" whole while "Das war 1990. Dann" still splits.
    private val deMarks = Marks(
        CLOSERS + "“‘«‹", OPENERS + "„‚»›", TOKEN_PREFIX + "„‚»›", narrationDash = true, ordinalDigits = 2,
    )

    private fun marks(language: BookLanguage): Marks = when (language) {
        BookLanguage.EN -> enMarks
        BookLanguage.TR -> trMarks
        BookLanguage.ES -> esMarks
        BookLanguage.DE -> deMarks
    }

    fun split(text: String, language: BookLanguage): List<Span> {
        if (text.isBlank()) return emptyList()
        val shaped = sentences(text, language).flatMap { splitLong(text, it) }
        return mergeShort(shaped)
    }

    private fun sentences(text: String, language: BookLanguage): List<Span> {
        val marks = marks(language)
        val out = mutableListOf<Span>()
        val n = text.length
        var start = skipSpaces(text, 0)
        var i = start
        while (i < n) {
            if (text[i] !in TERMINATORS) {
                i++
                continue
            }
            val runStart = i
            while (i < n && text[i] in TERMINATORS) i++
            val runEnd = i
            while (i < n && text[i] in marks.closers) i++
            val pieceEnd = i
            // A break needs whitespace and then a sentence-start character; this alone covers
            // `"Gel!" dedi.` and "late... and" (lowercase never starts a sentence).
            if (i >= n || !text[i].isWhitespace()) continue
            val next = skipSpaces(text, i)
            if (next >= n || !startsSentence(text, next, marks)) continue
            if (isSuppressed(text, runStart, runEnd, language, marks)) continue
            out += Span(start, pieceEnd)
            start = next
            i = next
        }
        if (start < n) out += trim(text, start, n)
        return out
    }

    private fun startsSentence(text: String, at: Int, marks: Marks): Boolean {
        val c = text[at]
        if (c in DASHES && marks.narrationDash) {
            val after = skipSpaces(text, at + 1)
            return after >= text.length || !text[after].isLowerCase()
        }
        return c.isUpperCase() || c.isDigit() || c in marks.openers || c in DASHES
    }

    private fun isSuppressed(text: String, runStart: Int, runEnd: Int, language: BookLanguage, marks: Marks): Boolean {
        if (runEnd - runStart != 1 || text[runStart] != '.') return false
        val token = tokenBefore(text, runStart, marks.tokenPrefix)
        if (token.isEmpty()) return false
        if (token.lowercase(language.locale) in Abbreviations.nonBreaking(language)) return true
        if (token.length == 1 && token[0].isUpperCase()) return true // initials: J. R. R.
        // "1. Dünya Savaşı", "3. Oktober": an ordinal. Block-final digits never reach here (no following text).
        return token.length <= marks.ordinalDigits && token.all { it.isDigit() }
    }

    private fun tokenBefore(text: String, end: Int, prefix: String): String {
        var s = end
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        return text.substring(s, end).trimStart { it in prefix }
    }

    private fun splitLong(text: String, span: Span): List<Span> {
        val out = mutableListOf<Span>()
        var s = span.start
        val e = span.end
        while (e - s > MAX_SEGMENT_CHARS) {
            val cut = cutPoint(text, s, s + MAX_SEGMENT_CHARS)
            out += trim(text, s, cut)
            s = skipSpaces(text, cut)
        }
        if (s < e) out += trim(text, s, e)
        return out
    }

    /** Best cut for a piece starting at [s] that must end by [limit]: clause mark, else space, else hard. */
    private fun cutPoint(text: String, s: Int, limit: Int): Int {
        for (p in limit - 1 downTo s + 1) {
            val c = text[p]
            // ";:," stay with the left piece; a following space avoids cutting "1,000".
            if (c in CLAUSE_MARKS && (p + 1 >= text.length || text[p + 1].isWhitespace())) return p + 1
            // A dash opens the right piece, as it introduces the next clause.
            if (c in DASHES && text.substring(s, p).isNotBlank()) return p
        }
        for (p in limit downTo s + 1) if (text[p].isWhitespace()) return p
        return limit
    }

    private fun mergeShort(spans: List<Span>): List<Span> {
        if (spans.isEmpty()) return spans
        val out = mutableListOf<Span>()
        var cur = spans[0]
        for (next in spans.drop(1)) {
            cur = if (cur.length < MIN_SEGMENT_CHARS && next.end - cur.start <= MAX_SEGMENT_CHARS) {
                Span(cur.start, next.end)
            } else {
                out += cur
                next
            }
        }
        out += cur
        return out
    }

    private fun skipSpaces(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun trim(text: String, start: Int, end: Int): Span {
        var s = start
        var e = end
        while (s < e && text[s].isWhitespace()) s++
        while (e > s && text[e - 1].isWhitespace()) e--
        return Span(s, e)
    }
}
