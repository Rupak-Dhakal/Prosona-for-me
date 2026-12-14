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
 * number is one too, except where it reads as an exponent: written straight after (no space) a digit, a single letter
 * or a unit symbol, as in `10<sup>3</sup>`, `x<sup>2</sup>`, `m<sup>2</sup>`, `cm<sup>3</sup>`, `km<sup>2</sup>`. A
 * number after a word, punctuation or a space (`word<sup>2</sup>`, `said.<sup>3</sup>`) is a note reference. Symbols
 * and lists are never exponents. A kept exponent reads as its digits ("m2", "103"): the text keeps what was printed.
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

    /** [before] is the block's text up to the `<sup>`, as written (not yet cleaned). */
    fun isNoteMarker(sup: Element, before: CharSequence): Boolean {
        val text = sup.text()
        if (bracketed.matches(text)) return true
        if (!plain.matches(text)) return false
        if (sup.getAllElements().drop(1).any { it.isNamed("a") }) return true
        if (!bareNumber.matches(text)) return true
        return !isExponentBase(before)
    }

    /** True when [before] ends, with no space, in a digit, a lone letter or a unit symbol. */
    internal fun isExponentBase(before: CharSequence): Boolean {
        val last = before.lastOrNull() ?: return false
        if (last.isDigit()) return true
        if (!last.isLetter()) return false
        var start = before.length - 1
        while (start > 0 && before[start - 1].isLetter()) start--
        val word = before.subSequence(start, before.length).toString()
        return word.length == 1 || word in units
    }
}
