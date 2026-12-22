package app.dinle.core.search

import app.dinle.core.text.ArabicText
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.Normalizer

/** One chapter's display text, as the searcher needs it; [text] is `ChapterText.text`, so offsets are positions. */
data class SearchChapter(val chapterIndex: Int, val title: String, val text: String)

/**
 * A match at `[charOffset, charOffset + matchLength)` of the chapter's text. [snippet] is the cleaned-up context
 * shown in a result row; `[snippetMatchStart, snippetMatchStart + snippetMatchLength)` is the match inside it.
 */
data class SearchHit(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val matchLength: Int,
    val snippet: String,
    val snippetMatchStart: Int,
    val snippetMatchLength: Int,
)

/** The hits in reading order; [capped] is true when at least one further match exists beyond the last hit. */
data class SearchResult(val hits: List<SearchHit>, val capped: Boolean) {
    companion object {
        val EMPTY: SearchResult = SearchResult(emptyList(), capped = false)
    }
}

/**
 * A one-to-one, locale-free fold for search (spec §13.4).
 *
 * Every char maps to exactly one char, so an offset in the folded text is the same offset in the original and a hit
 * needs no mapping back. That rules out `String.lowercase()`, which can change the length (`İ` → `i̇`) and, under a
 * Turkish locale, maps `I` to `ı`. Turkish diacritics are dropped so a reader without a Turkish keyboard still finds
 * `ışık` by typing `isik`.
 * v1.8.0: Spanish and German letters fold the same way (`año` → `ano`, `Mädchen` → `madchen`, `canción` →
 * `cancion`); `ẞ` lowercases to `ß`, and `ß` ↔ `ss` is matched by the searcher, not here, to keep the fold one-to-one.
 * Every accented Latin letter does too (`ệ` → `e`, `ő` → `o`, `ș` → `s`), and the stroked ones that Unicode does not
 * decompose (`ł`, `đ`, `ø`). A letter that stands for two (`œ`, `æ`) only loses its case.
 * Cyrillic drops only marks that spelling leaves optional: `ё` → `е`, which most Russian books print anyway, and the
 * stressed `ѐ` and `ѝ`. `й`, `ї`, `і`, `є` and `ґ` are letters of their own ("їсти" is not "істи") and only lose case.
 * Arabic: `أ إ آ` → `ا`, `ى` → `ي`, `ة` → `ه`, and `٣` → `3`. What has no letter to fold to (harakat, tatweel) the searcher
 * skips.
 */
object TurkishFold {
    /** The folded form of [c]; any whitespace becomes a plain space, so a query's space matches a line break. */
    fun fold(c: Char): Char = when (c) {
        in LATIN -> latin[c - LATIN.first]
        in LATIN_ADDITIONAL -> latinAdditional[c - LATIN_ADDITIONAL.first]
        'ё', 'Ё', 'ѐ', 'Ѐ' -> 'е'
        'ѝ', 'Ѝ' -> 'и'
        // Arabic is typed without its hamzas, and a final ya or ta marbuta is as often written as its look-alike.
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى' -> 'ي'
        'ة' -> 'ه'
        in '٠'..'٩' -> '0' + (c - '٠')
        else -> if (c.isWhitespace()) ' ' else c.lowercaseChar()
    }

    // Tables, because a whole book is folded per search and Normalizer works on strings.
    private val LATIN: CharRange = '\u0000'..'\u024F'
    private val LATIN_ADDITIONAL: CharRange = '\u1E00'..'\u1EFF'
    private val latin: CharArray = LATIN.map(::foldLatin).toCharArray()
    private val latinAdditional: CharArray = LATIN_ADDITIONAL.map(::foldLatin).toCharArray()

    /** The base letter of [c] in lowercase: canonical decomposition puts it first, before its accents. */
    private fun foldLatin(c: Char): Char = when (c) {
        'ı' -> 'i'
        'Ł', 'ł' -> 'l'
        'Đ', 'đ' -> 'd'
        'Ø', 'ø', 'Ǿ', 'ǿ' -> 'o'
        else -> if (c.isWhitespace()) ' ' else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).first().lowercaseChar()
    }

    /** [s] folded char by char; the result has the same length as [s]. */
    fun fold(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = fold(s[i])
        return String(out)
    }
}

/**
 * Offline full-text search over a book's chapters (spec §13.4).
 *
 * Chapters are loaded one at a time through the caller's `load`, so only one chapter's text plus its folded copy is
 * in memory at once (beyond what the caller caches). The search is cancellable between chapters and every
 * [CHECK_EVERY_CHARS] characters inside one, so a new query typed by the reader stops the old scan promptly.
 */
class BookTextSearcher(
    private val maxHits: Int = MAX_HITS,
    private val snippetRadius: Int = 40,
) {
    /**
     * Searches chapters `0 until chapterCount` in order. A chapter `load` returns null for (unreadable) is skipped.
     * Matches do not overlap. Stops after [maxHits] hits; `capped` is set only when one more match exists, so a book
     * with exactly [maxHits] matches is not reported as "200+".
     */
    suspend fun search(query: String, chapterCount: Int, load: suspend (Int) -> SearchChapter?): SearchResult {
        val needle = normalizeQuery(query)
        if (needle.length < MIN_QUERY_CHARS) return SearchResult.EMPTY
        val hits = ArrayList<SearchHit>()
        val eszett = hasEszettForm(needle)
        for (index in 0 until chapterCount) {
            currentCoroutineContext().ensureActive()
            val chapter = load(index) ?: continue
            val scan = Scan.of(foldCancellable(chapter.text))
            val folded = scan.text
            var from = 0
            var nextCheck = CHECK_EVERY_CHARS
            while (true) {
                val at: Int
                val length: Int
                if (eszett) {
                    at = eszettIndexOf(folded, needle, from)
                    if (at < 0) break
                    length = eszettMatchLength(folded, at, needle)
                } else {
                    at = folded.indexOf(needle, from)
                    if (at < 0) break
                    length = needle.length
                }
                if (hits.size >= maxHits) return SearchResult(hits, capped = true)
                val start = scan.offset(at)
                hits += hitAt(chapter, start, endWithMarks(chapter.text, scan.offset(at + length - 1) + 1) - start)
                from = at + length
                if (from >= nextCheck) {
                    currentCoroutineContext().ensureActive()
                    nextCheck = from + CHECK_EVERY_CHARS
                }
            }
        }
        return SearchResult(hits, capped = false)
    }

    /**
     * The folded text a query is looked up in. Hindi spells one word with or without a zero-width joiner (`क्‍या`, `क्या`)
     * and a keyboard seldom types it, so joiners are left out here, as they are from the query. So are the harakat and
     * tatweel of Arabic ("مُـحَمَّد" is "محمد"), and a letter stored as a shaped glyph becomes its letters (`ﻻ` → `لا`).
     * [offset] leads back to the chapter's own text. A chapter with none of these is scanned as it is.
     */
    private class Scan(val text: String, private val offsets: IntArray?) {
        fun offset(at: Int): Int = offsets?.get(at) ?: at

        companion object {
            fun of(folded: String): Scan {
                if (folded.none { isSkipped(it) || ArabicText.isPresentationForm(it) }) return Scan(folded, null)
                val out = StringBuilder(folded.length)
                var offsets = IntArray(folded.length)
                folded.forEachIndexed { at, c ->
                    for (letter in lettersOf(c)) {
                        if (out.length == offsets.size) offsets = offsets.copyOf(offsets.size * 2)
                        offsets[out.length] = at
                        out.append(letter)
                    }
                }
                return Scan(out.toString(), offsets)
            }
        }
    }

    /** The end of a match, moved past the harakat of its last letter, so that the highlight covers all of it. */
    private fun endWithMarks(text: String, end: Int): Int {
        var i = end
        while (i < text.length && ArabicText.isMark(text[i])) i++
        return i
    }

    /** Trims, collapses whitespace runs to one space and folds, so the query compares with folded text directly. */
    fun normalizeQuery(query: String): String {
        val out = StringBuilder(query.length)
        // Composed first: a mark typed on its own must still make й or ї, whose bare и and і are other letters.
        for (c in Normalizer.normalize(query, Normalizer.Form.NFC)) {
            if (c in COMBINING_MARKS) continue // a mark with no composed letter: the letter alone is its fold
            for (f in lettersOf(TurkishFold.fold(c))) {
                if (f != ' ') {
                    out.append(f)
                } else if (out.isNotEmpty() && out[out.length - 1] != ' ') {
                    out.append(' ')
                }
            }
        }
        if (out.isNotEmpty() && out[out.length - 1] == ' ') out.setLength(out.length - 1)
        return out.toString()
    }

    /** A query with `ß` or `ss` also finds the other spelling ("Straße" / "Strasse"); others keep the plain scan. */
    private fun hasEszettForm(needle: String): Boolean = 'ß' in needle || "ss" in needle

    private fun eszettIndexOf(folded: String, needle: String, from: Int): Int {
        for (at in from until folded.length) if (eszettMatchLength(folded, at, needle) > 0) return at
        return -1
    }

    /**
     * The length in [folded] of a match of [needle] at [at], or -1. `ß` in either one matches `ss` in the other, so a
     * match may be shorter or longer than the query; the fold stays one-to-one, so the length is exact in the
     * original text too.
     */
    internal fun eszettMatchLength(folded: String, at: Int, needle: String): Int {
        var t = at
        var n = 0
        while (n < needle.length) {
            if (t >= folded.length) return -1
            val nc = needle[n]
            val tc = folded[t]
            when {
                nc == tc -> { t++; n++ }
                nc == 'ß' && tc == 's' && folded.getOrNull(t + 1) == 's' -> { t += 2; n++ }
                nc == 's' && tc == 'ß' && needle.getOrNull(n + 1) == 's' -> { t++; n += 2 }
                else -> return -1
            }
        }
        return t - at
    }

    private suspend fun foldCancellable(text: String): String {
        val out = CharArray(text.length)
        for (i in text.indices) {
            if (i > 0 && i % CHECK_EVERY_CHARS == 0) currentCoroutineContext().ensureActive()
            out[i] = TurkishFold.fold(text[i])
        }
        return String(out)
    }

    private fun hitAt(chapter: SearchChapter, start: Int, length: Int): SearchHit {
        val snip = Snippets.around(chapter.text, start, start + length, snippetRadius)
        return SearchHit(
            chapterIndex = chapter.chapterIndex,
            chapterTitle = chapter.title,
            charOffset = start,
            matchLength = length,
            snippet = snip.text,
            snippetMatchStart = snip.matchStart,
            snippetMatchLength = snip.matchLength,
        )
    }

    companion object {
        const val MIN_QUERY_CHARS: Int = 2
        const val MAX_HITS: Int = 200
        private val COMBINING_MARKS: CharRange = '\u0300'..'\u036F'
        private val JOINERS: CharRange = '\u200C'..'\u200D'

        /** Characters a match looks past, in the book and in the query. */
        private fun isSkipped(c: Char): Boolean =
            c in JOINERS || c == ArabicText.TATWEEL || ArabicText.isMark(c) || c in ArabicText.DIRECTION_MARKS

        /** The folded letters that folded [c] counts as: none, itself, or those of a shaped Arabic glyph. */
        private fun lettersOf(c: Char): String = when {
            isSkipped(c) -> ""
            ArabicText.isPresentationForm(c) -> TurkishFold.fold(ArabicText.unfold(c)).filterNot(::isSkipped)
            else -> c.toString()
        }

        private const val CHECK_EVERY_CHARS: Int = 65_536
    }
}

/** The context shown around one match: whitespace collapsed, cut at word boundaries, `…` where text was cut. */
internal object Snippets {
    data class Snippet(val text: String, val matchStart: Int, val matchLength: Int)

    private const val ELLIPSIS: Char = '…'

    fun around(text: String, start: Int, end: Int, radius: Int): Snippet {
        var from = (start - radius).coerceAtLeast(0)
        var to = (end + radius).coerceAtMost(text.length)
        // Mid-word on the left: drop the partial word, unless the whole window is one word (then cut hard).
        if (from > 0 && !text[from - 1].isWhitespace()) {
            var i = from
            while (i < start && !text[i].isWhitespace()) i++
            if (i < start) from = i
        }
        if (to < text.length && !text[to].isWhitespace()) {
            var j = to
            while (j > end && !text[j - 1].isWhitespace()) j--
            if (j > end) to = j
        }
        val body = StringBuilder(to - from)
        var matchStart = 0
        var matchEnd = 0
        for (i in from until to) {
            // The match starts and ends on non-whitespace (the query is trimmed), so these land on real chars.
            if (i == start) matchStart = body.length
            if (i == end) matchEnd = body.length
            val c = text[i]
            if (!c.isWhitespace()) {
                body.append(c)
            } else if (body.isNotEmpty() && body[body.length - 1] != ' ') {
                body.append(' ')
            }
        }
        if (end == to) matchEnd = body.length
        if (body.isNotEmpty() && body[body.length - 1] == ' ') body.setLength(body.length - 1)
        val cutLeft = hasTextBefore(text, from)
        val cutRight = hasTextAfter(text, to)
        val prefix = if (cutLeft) 1 else 0
        val snippet = buildString(body.length + 2) {
            if (cutLeft) append(ELLIPSIS)
            append(body)
            if (cutRight) append(ELLIPSIS)
        }
        return Snippet(snippet, matchStart + prefix, matchEnd - matchStart)
    }

    // Only real text counts as cut: a chapter that merely starts or ends with whitespace gets no ellipsis.
    private fun hasTextBefore(text: String, from: Int): Boolean {
        for (i in from - 1 downTo 0) if (!text[i].isWhitespace()) return true
        return false
    }

    private fun hasTextAfter(text: String, to: Int): Boolean {
        for (i in to until text.length) if (!text[i].isWhitespace()) return true
        return false
    }
}
