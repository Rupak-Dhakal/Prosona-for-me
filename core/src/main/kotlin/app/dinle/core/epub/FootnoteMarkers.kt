package app.dinle.core.epub

import org.jsoup.nodes.Element

/**
 * v1.6.2: is a `<sup>` a footnote reference (skipped: "word¹" would be read "word one") or part of the text (kept)?
 *
 * A footnote marker's whole text is one of: a number (`1`, `12`), a list or range of numbers (`1, 2`, `1–3`), a run of
 * note symbols (`*`, `**`, `†`, `‡`, `§`, `¶`), or any of those in brackets or parentheses (`[1]`, `(12)`, `[*]`).
 * Anything else (`nd`, `th`, `n`, `−1`, `2x`) is never a marker and stays.
 *
 * A marker in brackets, or with a link inside (`<sup><a href="#n1">1</a></sup>`), is always a note reference. A bare
 * number is one too, except where it reads as an exponent ([isExponentBase]): written straight after (no space) a
 * digit, a single letter, a unit symbol, a math function, a short variable product in an equation, or a bracketed math
 * group, as in `10<sup>3</sup>`, `x<sup>2</sup>`, `m<sup>2</sup>`, `km<sup>2</sup>`, `sin<sup>2</sup>x`,
 * `E = mc<sup>2</sup>`, `(a + b)<sup>2</sup>`. A number after a word, punctuation, a space or a bracketed aside
 * (`word<sup>2</sup>`, `said.<sup>3</sup>`, `(late)<sup>1</sup>`, `(1998)<sup>2</sup>`) is a note reference. Symbols and
 * lists are never exponents. A kept exponent reads as its digits ("m2", "103"): the text keeps what was printed.
 */
internal object FootnoteMarkers {
    private const val BODY = "(?:\\d{1,4}(?:\\s*[,–—-]\\s*\\d{1,4})*|[*†‡§¶]{1,4})"
    private val plain = Regex("^\\s*$BODY\\s*$")
    private val bracketed = Regex("^\\s*(?:\\[\\s*$BODY\\s*]|\\(\\s*$BODY\\s*\\))\\s*$")
    private val bareNumber = Regex("^\\s*\\d{1,4}\\s*$")

    /** Unit symbols an exponent may follow (single letters are covered by the one-letter rule). Case matters: "Pa". */
    private val units: Set<String> = setOf(
        "mm", "cm", "dm", "km", "nm", "µm", "μm", "ft", "yd", "mi", "ha",
        "ms", "ns", "µs", "μs", "kg", "mg", "µg", "μg", "ml", "mL", "cl", "dl",
        "Hz", "kHz", "MHz", "GHz", "kW", "MW", "kJ", "Pa", "kPa", "MPa", "hPa", "mol", "rad",
    )

    /** Function names an exponent may follow: `sin<sup>2</sup>x` is "sine squared of x", not a note on "sin". */
    private val functions: Set<String> = setOf("sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "exp")

    /**
     * Operators that make an equation. '-' and '/' double as prose punctuation ("co-op", "and/or"): they count only
     * when spaced or not written straight after a letter ([operatorBefore]).
     */
    private const val OPERATORS = "=+-−×·/±÷"

    /** A math atom: a number, a variable with an optional coefficient, index or prime (`x`, `2x`, `x1`, `x′`). */
    private val atom = Regex("^(?:\\d+(?:[.,]\\d+)?|\\d*\\p{L}\\d*['′″]*)$")
    private val year = Regex("^(?:1\\d|20)\\d\\d$")

    /** Brackets, spaces and [OPERATORS], '-' last so it is not read as a range. */
    private val atomSplit = Regex("[\\s()\\[\\]=+−×·/±÷-]+")

    /** [before] is the block's text up to the `<sup>`, as written (not yet cleaned). */
    fun isNoteMarker(sup: Element, before: CharSequence): Boolean {
        val text = sup.text()
        if (bracketed.matches(text)) return true
        if (!plain.matches(text)) return false
        if (sup.getAllElements().drop(1).any { it.isNamed("a") }) return true
        if (!bareNumber.matches(text)) return true
        return !isExponentBase(before)
    }

    /**
     * True when [before] ends, with no space, in: a digit; a lone letter; a unit symbol; a math function; a 2–3 letter
     * variable product right after an operator (`= mc`, `+ ab`); or a closing bracket whose group is math.
     */
    internal fun isExponentBase(before: CharSequence): Boolean {
        val last = before.lastOrNull() ?: return false
        if (last.isDigit()) return true
        if (last == ')' || last == ']') return isMathGroup(before)
        if (!last.isLetter()) return false
        var start = before.length - 1
        while (start > 0 && before[start - 1].isLetter()) start--
        val word = before.subSequence(start, before.length).toString()
        return word.length == 1 || word in units || word in functions || (word.length <= 3 && operatorBefore(before, start))
    }

    /**
     * Whether an equation operator precedes [start] (spaces skipped): "E = mc" is a formula, "said it" is prose. A '-'
     * or '/' written straight after a letter is a hyphen or a slash in a word ("co-op", "and/or"), not an operator.
     */
    private fun operatorBefore(before: CharSequence, start: Int): Boolean {
        var i = start - 1
        while (i >= 0 && before[i].isWhitespace()) i--
        if (i < 0 || before[i] !in OPERATORS) return false
        val spaced = i < start - 1
        return before[i] !in "-/" || spaced || i == 0 || !before[i - 1].isLetter()
    }

    /**
     * Whether the bracketed group [before] ends with is math: every part between operators is a math atom or a function,
     * and the group either holds an operator (`(a + b)`, `(x-1)`, `(1/2)`) or is a single atom (`(x)`, `(2x)`). Words
     * (`(late)`, `(well-known)`, `(see p. 3)`) and a bare year (`(1998)`) are asides that a note number may follow.
     */
    private fun isMathGroup(before: CharSequence): Boolean {
        val open = openingBracket(before) ?: return false
        val group = before.subSequence(open + 1, before.length - 1).toString().trim()
        val parts = group.split(atomSplit).filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { !atom.matches(it) && it !in functions }) return false
        if (group.any { it in OPERATORS }) return true
        return parts.size == 1 && !year.matches(parts[0])
    }

    /** Index of the bracket that opens the group [before] ends with, nested groups skipped; null when unbalanced. */
    private fun openingBracket(before: CharSequence): Int? {
        var depth = 0
        for (i in before.indices.reversed()) {
            when (before[i]) {
                ')', ']' -> depth++
                '(', '[' -> if (--depth == 0) return i
            }
        }
        return null
    }
}
