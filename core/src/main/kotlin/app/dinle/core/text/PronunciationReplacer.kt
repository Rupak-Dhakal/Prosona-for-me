package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import java.text.Normalizer

/**
 * One user rule (v1.2 spec §2.2): whole-word [source] is spoken as [replacement]. [isBookScoped] rules belong to the
 * open book and always beat global ones for the same text.
 */
data class PronunciationRule(
    val source: String,
    val replacement: String,
    val caseSensitive: Boolean,
    val isBookScoped: Boolean,
)

/**
 * Where a rule matched: [start, end) into the scanned text. [overridesGlobal]: a book rule won here although a global
 * rule matched too (the rule editor's preview says so).
 */
data class PronunciationMatch(val start: Int, val end: Int, val rule: PronunciationRule, val overridesGlobal: Boolean = false)

/**
 * Applies pronunciation rules to text before synthesis (v1.2 spec §2.2). Never a regex built from user text: rules go
 * into two character tries (exact and case-folded), and one left-to-right scan emits each replacement once and moves
 * past it, so the output is never re-scanned. That makes the scan linear in the text (times the longest source) and
 * makes cycles (A → B, B → A) or growth ("foo" → "foobar") impossible.
 *
 * Matches are whole words: a source that starts (ends) with a letter or digit only matches where the text has no
 * letter or digit just before (after) it. Unicode-aware, so "Hamlet'in", "(Ophelia)" and Turkish letters work.
 * v1.4.1 §3.1: an abbreviation-shaped source (it ends with "." and holds a letter or digit: "e.g.", "vb.", "et al.")
 * also needs a non-word character or the end after it, so "e.g." never matches inside "e.g.x". A symbol-only source
 * ("&", "%") keeps matching anywhere, as before.
 * Case-insensitive folding is per character, so offsets never shift: Turkish maps I→ı and İ→i, every other language
 * maps both to i. Precedence at one position: book rules over global ones, then the longest source, then a
 * case-sensitive rule over a folded one, then the earlier rule in the list.
 */
class PronunciationReplacer(rules: List<PronunciationRule>, private val language: BookLanguage) {
    private val exact = Node()
    private val folded = Node()
    private val turkish = language == BookLanguage.TR

    /** True when no usable rule was given: [apply] then returns its input as is. */
    val isEmpty: Boolean

    init {
        var added = 0
        rules.forEachIndexed { order, rule ->
            val source = Normalizer.normalize(rule.source.withoutInvisible().trim(), Normalizer.Form.NFC)
            if (source.isEmpty()) return@forEachIndexed
            val root = if (rule.caseSensitive) exact else folded
            var node = root
            for (c in source) {
                val key = if (rule.caseSensitive) c else fold(c)
                node = node.children.getOrPut(key) { Node() }
            }
            val candidate = Terminal(
                rule, source.length, order,
                startsWord = isWordChar(source[0]),
                endsWord = isWordChar(source.last()) || isAbbreviation(source),
            )
            if (node.terminal == null || candidate.beats(node.terminal!!)) node.terminal = candidate
            if (!rule.isBookScoped) node.hasGlobal = true
            added++
        }
        isEmpty = added == 0
    }

    /** [text] with every match replaced; the same instance when nothing matched (no allocation). */
    fun apply(text: String): String {
        if (isEmpty || text.isEmpty()) return text
        var out: StringBuilder? = null
        var copied = 0
        scan(text) { match ->
            val sb = out ?: StringBuilder(text.length + 16).also { out = it }
            val replacement = match.rule.replacement.trim()
            sb.append(text, copied, match.start).append(replacement)
            // v1.4.1 §3.1: "…, etc." ending the sentence also ends it when spoken; keep its period for prosody, as the
            // normalizer does for its own abbreviations.
            if (match.end == text.length && isAbbreviation(match.rule.source.trim()) && !endsSentence(replacement)) sb.append('.')
            copied = match.end
        }
        val sb = out ?: return text
        return sb.append(text, copied, text.length).toString()
    }

    /** The matches [apply] would replace, left to right; for the rule editor's live preview. */
    fun matches(text: String): List<PronunciationMatch> {
        if (isEmpty || text.isEmpty()) return emptyList()
        val out = ArrayList<PronunciationMatch>()
        scan(text) { out += it }
        return out
    }

    /**
     * The pre-synthesis seam (spec §2.2): [display] is a segment's display text and [speakText] its stored
     * normalized form. With no match the stored form is returned untouched (bit-identical to v1.1); otherwise the
     * replaced display text goes through [SpeechNormalizer] again, so a rule can be written as the book prints it
     * ("Dr.", "1923") and a replacement still gets numbers and abbreviations spoken. Zero-width joiners (Hindi) and
     * tatweel (Arabic) never matter to a match: a keyboard seldom types the ones a book prints.
     */
    fun speakText(display: String, speakText: String): String {
        if (isEmpty) return speakText
        val written = display.withoutInvisible()
        val replaced = apply(written)
        return if (replaced === written) speakText else SpeechNormalizer.normalize(replaced, language)
    }

    private inline fun scan(text: String, emit: (PronunciationMatch) -> Unit) {
        val n = text.length
        var i = 0
        while (i < n) {
            // A source that starts with a word character cannot start inside a word.
            val inWord = i > 0 && isWordChar(text[i - 1]) && isWordChar(text[i])
            val best = if (inWord) null else longestAt(text, i)
            if (best == null) {
                i++
                continue
            }
            emit(best)
            i = best.end
        }
    }

    /** The winning match starting at [start], walking both tries; null if none ends on a word boundary. */
    private fun longestAt(text: String, start: Int): PronunciationMatch? {
        var winner: Terminal? = null
        var globalSeen = false
        fun consider(t: Terminal, hasGlobal: Boolean) {
            val end = start + t.length
            val endOk = !t.endsWord || end == text.length || !isWordChar(text[end])
            val startOk = !t.startsWord || start == 0 || !isWordChar(text[start - 1])
            if (!endOk || !startOk) return
            if (hasGlobal) globalSeen = true
            val w = winner
            if (w == null || t.beats(w)) winner = t
        }
        walk(exact, text, start, folding = false) { node -> consider(node.terminal!!, node.hasGlobal) }
        walk(folded, text, start, folding = true) { node -> consider(node.terminal!!, node.hasGlobal) }
        val w = winner ?: return null
        return PronunciationMatch(start, start + w.length, w.rule, overridesGlobal = w.rule.isBookScoped && globalSeen)
    }

    /** Calls [onTerminal] for every node on the path from [start] that ends a rule. */
    private inline fun walk(root: Node, text: String, start: Int, folding: Boolean, onTerminal: (Node) -> Unit) {
        var node = root
        var j = start
        while (j < text.length) {
            val c = text[j]
            node = node.children[if (folding) fold(c) else c] ?: return
            j++
            if (node.terminal != null) onTerminal(node)
        }
    }

    /** One character, case-folded without changing length (spec §2.2: Turkish-aware for "tr", ROOT otherwise). */
    private fun fold(c: Char): Char = when {
        turkish && c == 'I' -> 'ı'
        c == 'İ' -> 'i'
        else -> Character.toLowerCase(c)
    }

    /** Without the characters that only shape or steer the line: joiners, and in an Arabic book tatweel and direction marks. */
    private fun String.withoutInvisible(): String = if (any(::isInvisible)) filterNot(::isInvisible) else this

    private fun isInvisible(c: Char): Boolean = c == '\u200C' || c == '\u200D' ||
        (language == BookLanguage.AR && (c == ArabicText.TATWEEL || c in ArabicText.DIRECTION_MARKS))

    private class Node {
        val children: HashMap<Char, Node> = HashMap(4)
        var terminal: Terminal? = null

        /** A global rule ends here too (it may have lost to a book rule for the same text). */
        var hasGlobal: Boolean = false
    }

    private class Terminal(
        val rule: PronunciationRule,
        val length: Int,
        val order: Int,
        val startsWord: Boolean,
        val endsWord: Boolean,
    ) {
        fun beats(other: Terminal): Boolean = when {
            rule.isBookScoped != other.rule.isBookScoped -> rule.isBookScoped
            length != other.length -> length > other.length
            rule.caseSensitive != other.rule.caseSensitive -> rule.caseSensitive
            else -> order < other.order
        }
    }

    companion object {
        /** "e.g.", "vb.", "a.k.a.", "et al.": a dot-terminated source with a word in it needs a boundary after it. */
        private fun isAbbreviation(source: String): Boolean = source.isNotEmpty() && source.last() == '.' && source.any(::isWordChar)

        private fun endsSentence(replacement: String): Boolean = replacement.lastOrNull()?.let { it in ".!?…" } ?: false

        /** No rules: every call returns its input. */
        val NONE: PronunciationReplacer = PronunciationReplacer(emptyList(), BookLanguage.EN)

        /**
         * Letters, digits and combining marks are word characters (a decomposed "i̇" stays one word). Surrogate halves
         * count too, so a match never ends inside a supplementary character.
         */
        fun isWordChar(c: Char): Boolean {
            if (Character.isLetterOrDigit(c) || Character.isSurrogate(c)) return true
            val type = Character.getType(c)
            return type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt()
        }
    }
}
