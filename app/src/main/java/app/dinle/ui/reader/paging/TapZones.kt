package app.dinle.ui.reader.paging

/** What a single tap on a HORIZONTAL page does, by where it lands (spec §3.1). */
enum class TapZone { PREVIOUS_PAGE, TOGGLE_CHROME, NEXT_PAGE }

/** The first quarter of the page width, from the edge where a line starts, turns back. */
private const val PREVIOUS_ZONE_END = 0.25f

/** The last quarter turns forward. */
private const val NEXT_ZONE_START = 0.75f

/**
 * The zone of a tap at [x] px (from the left) on a page [width] px wide: left 25 % turns back, right 25 % turns
 * forward, and the middle 50 % (both boundaries included) toggles the reader chrome. A degenerate width toggles, never
 * turns a page. In a right-to-left book ([rtl], the book's direction and not the UI's) the two outer zones swap, as the
 * pager's swipe does: the next page lies to the left.
 */
fun tapZone(x: Float, width: Float, rtl: Boolean): TapZone {
    if (width <= 0f || x.isNaN()) return TapZone.TOGGLE_CHROME
    val fraction = (if (rtl) width - x else x) / width
    return when {
        fraction < PREVIOUS_ZONE_END -> TapZone.PREVIOUS_PAGE
        fraction > NEXT_ZONE_START -> TapZone.NEXT_PAGE
        else -> TapZone.TOGGLE_CHROME
    }
}
