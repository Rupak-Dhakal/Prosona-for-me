package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.MAX_SEGMENT_CHARS
import app.dinle.core.model.MIN_SEGMENT_CHARS

/**
 * Splits one cleaned block into speech/highlight segments (§3.2). Pure Kotlin on purpose: ICU's
 * BreakIterator differs across Android versions, and segment offsets must be identical on every device and engine.
 */
object Segmenter {
    private const val TERMINATORS = ".!?…"
    private const val DASHES = "—–"

    fun split(text: String, language: BookLanguage): List<Span> {
        if (text.isBlank()) return emptyList()
        val clauseMarks = LanguageProfile.of(language).sentenceMarks.clauseMarks
        val shaped = sentences(text, language).flatMap { splitLong(text, it, clauseMarks) }
        return mergeShort(shaped)
    }

    private fun sentences(text: String, language: BookLanguage): List<Span> {
        val marks = LanguageProfile.of(language).sentenceMarks
        val terminators = TERMINATORS + marks.dandas + marks.moreTerminators
        val out = mutableListOf<Span>()
        val n = text.length
        var start = skipSpaces(text, 0)
        var i = start
        while (i < n) {
            if (text[i] !in terminators) {
                i++
                continue
            }
            val runStart = i
            while (i < n && text[i] in terminators) i++
            val runEnd = i
            val danda = (runStart until runEnd).any { text[it] in marks.dandas }
            if (danda) i = skipVerseNumber(text, runStart, runEnd, marks)
            i = skipClosers(text, i, marks)
            val pieceEnd = i
            // A break needs whitespace and then a sentence-start character; this alone covers
            // `"Gel!" dedi.` and "late... and" (lowercase never starts a sentence).
            if (i >= n || !(danda || text[i].isWhitespace())) continue
            val next = skipSpaces(text, i)
            if (next >= n) continue
            val starts = startsSentence(text, next, marks) ||
                (danda && text[next].isLetterOrDigit()) ||
                (marks.caseless && isCaseless(text[next]) && !trailsOff(text, runStart, runEnd))
            if (!starts) continue
            if (isSuppressed(text, runStart, runEnd, language, marks)) continue
            out += Span(start, pieceEnd)
            start = next
            i = next
        }
        if (start < n) out += trim(text, start, n)
        return out
    }

    /** Past the closing marks at [from]; a language with spaced closers also takes one after a space ("Viens ! »"). */
    private fun skipClosers(text: String, from: Int, marks: SentenceMarks): Int {
        var i = from
        while (true) {
            while (i < text.length && text[i] in marks.closers) i++
            if (marks.spacedClosers.isEmpty()) return i
            val next = skipSpaces(text, i)
            if (next == i || next >= text.length || text[next] !in marks.spacedClosers) return i
            i = next + 1
        }
    }

    /** "॥ ४७ ॥" closes a verse with its number: past the second double danda, or [runEnd] when there is none. */
    private fun skipVerseNumber(text: String, runStart: Int, runEnd: Int, marks: SentenceMarks): Int {
        if (text[runStart] != '॥' && runEnd - runStart < 2) return runEnd
        val number = skipSpaces(text, runEnd)
        var i = number
        while (i < text.length && (text[i].isDigit() || (i > number && text[i] in ".-–"))) i++
        if (i == number) return runEnd
        val close = skipSpaces(text, i)
        i = close
        while (i < text.length && text[i] in marks.dandas) i++
        return if (i == close) runEnd else i
    }

    private fun isCaseless(c: Char): Boolean = Character.getType(c) == Character.OTHER_LETTER.toInt()

    /** "वह… चला गया": without capitals, dots alone cannot be told from a pause inside the sentence. */
    private fun trailsOff(text: String, runStart: Int, runEnd: Int): Boolean =
        text[runStart] == '…' || (runEnd - runStart > 1 && (runStart until runEnd).all { text[it] in ".…" })

    private fun startsSentence(text: String, at: Int, marks: SentenceMarks): Boolean {
        val c = text[at]
        if (c in DASHES && marks.narrationDash) {
            val after = skipSpaces(text, at + 1)
            return after >= text.length || !text[after].isLowerCase()
        }
        return c.isUpperCase() || c.isDigit() || c in marks.openers || c in DASHES
    }

    private fun isSuppressed(text: String, runStart: Int, runEnd: Int, language: BookLanguage, marks: SentenceMarks): Boolean {
        if (runEnd - runStart != 1 || text[runStart] != '.') return false
        val token = tokenBefore(text, runStart, marks.tokenPrefix)
        if (token.isEmpty()) return false
        if (token.lowercase(language.locale) in Abbreviations.nonBreaking(language)) return true
        if (token.length == 1 && token[0] in marks.units && followsNumber(text, runStart)) return false
        if (token.length == 1 && (token[0].isUpperCase() || (marks.caseless && isCaseless(token[0])))) return true // initials: J. R. R.
        // "आई.ए.एस. अफ़सर", "أ.د. سمير"
        if (marks.caseless && '.' in token && token.any(::isCaseless) && token.split('.').all { it.length <= marks.dottedPartMax }) return true
        // "1. Dünya Savaşı", "3. Oktober": an ordinal. Block-final digits never reach here (no following text).
        return token.length <= marks.ordinalDigits && token.all { it.isDigit() }
    }

    /** "1990 م.": the one-letter token that ends at [end] has a number before it. */
    private fun followsNumber(text: String, end: Int): Boolean {
        var i = end - 2
        while (i >= 0 && text[i].isWhitespace()) i--
        return i >= 0 && text[i].isDigit()
    }

    private fun tokenBefore(text: String, end: Int, prefix: String): String {
        var s = end
        while (s > 0 && !text[s - 1].isWhitespace()) s--
        return text.substring(s, end).trimStart { it in prefix }
    }

    private fun splitLong(text: String, span: Span, clauseMarks: String): List<Span> {
        val out = mutableListOf<Span>()
        var s = span.start
        val e = span.end
        while (e - s > MAX_SEGMENT_CHARS) {
            val cut = cutPoint(text, s, s + MAX_SEGMENT_CHARS, clauseMarks)
            out += trim(text, s, cut)
            s = skipSpaces(text, cut)
        }
        if (s < e) out += trim(text, s, e)
        return out
    }

    /** Best cut for a piece starting at [s] that must end by [limit]: clause mark, else space, else hard. */
    private fun cutPoint(text: String, s: Int, limit: Int, clauseMarks: String): Int {
        for (p in limit - 1 downTo s + 1) {
            val c = text[p]
            // ";:," stay with the left piece; a following space avoids cutting "1,000".
            if (c in clauseMarks && (p + 1 >= text.length || text[p + 1].isWhitespace())) return p + 1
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
