package app.dinle.ui.reader.paging

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * §14.2: the quiet way back after a scrubber or "Go to page" jump: the page the user jumped away from, shown as the
 * `‹ X` link in the compact page row. Pages are slice indices (0-based). It has no expiry: it lasts until it is used,
 * replaced by a new jump, cleared by a short one, or dropped with the pagination it belongs to (the caller keys it on
 * the slices). Pure (no Compose, no clock) so the rule is JVM-tested.
 */
data class PageReturn(val fromPage: Int) {
    companion object {
        /** A jump of fewer pages is just a page turn: it needs no way back. */
        const val MIN_JUMP_PAGES: Int = 2

        /** The way back after a jump [from] → [to], or null when it is too short to need one. */
        fun after(from: Int, to: Int): PageReturn? = if (abs(to - from) >= MIN_JUMP_PAGES) PageReturn(from) else null
    }
}

/**
 * The page under the scrubber's thumb: [fraction] (clamped to 0..1, NaN as 0) mapped onto 0..pageCount-1 and rounded
 * to the nearest page, so that [scrubberFraction] round-trips exactly.
 */
fun scrubberPage(fraction: Float, pageCount: Int): Int {
    if (pageCount <= 1) return 0
    val clamped = if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f)
    return (clamped * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
}

/** The thumb position for [page]: the inverse of [scrubberPage]. A single page (or none) sits at the start. */
fun scrubberFraction(page: Int, pageCount: Int): Float {
    if (pageCount <= 1) return 0f
    return page.coerceIn(0, pageCount - 1).toFloat() / (pageCount - 1)
}

/**
 * The "Go to page" field's value as a 0-based page, or null while "Go" must stay disabled. The user types 1-based
 * page numbers. Only the digits of a keyboard the app speaks pass (after trimming), ASCII and since v1.8.0 Arabic-Indic:
 * `Char.isDigit` would also accept every other Unicode digit, and a sign or an exponent is never a page number. Overflow is null, not a wrapped value.
 */
fun parseGoToPage(text: String, pageCount: Int): Int? {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || !trimmed.all { it in '0'..'9' || it in '٠'..'٩' }) return null
    val page = trimmed.toIntOrNull() ?: return null
    return if (page in 1..pageCount) page - 1 else null
}
