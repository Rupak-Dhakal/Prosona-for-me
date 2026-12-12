package app.dinle.ui.reader.paging

import app.dinle.core.model.ChapterText

/** A chapter-local half-open char range [startCharOffset, endCharOffset) shown on one page (spec §3.2). */
data class PageSlice(val startCharOffset: Int, val endCharOffset: Int)

/**
 * The page whose slice contains [charOffset]. Slices are contiguous, so an offset in the text between two blocks maps
 * to the page that absorbed it. An offset at or beyond the end maps to the last page, a negative one to page 0.
 */
fun List<PageSlice>.pageIndexFor(charOffset: Int): Int {
    if (isEmpty() || charOffset <= 0) return 0
    if (charOffset >= last().endCharOffset) return lastIndex
    // The last slice that starts at or before the offset.
    var lo = 0
    var hi = lastIndex
    while (lo < hi) {
        val mid = (lo + hi + 1) ushr 1
        if (this[mid].startCharOffset <= charOffset) lo = mid else hi = mid - 1
    }
    return lo
}

/**
 * One block's portion of a page, in chapter offsets [start, end). The page renders
 * `chapter.text.substring(start, end)` with `ReaderBlock`; a block-local mark maps by `chapterOffset - start`.
 * [isBlockStart] / [isBlockEnd] say whether the fragment begins / finishes its block (a split block continues on the
 * previous / next page).
 */
data class PageFragment(
    val blockIndex: Int,
    val start: Int,
    val end: Int,
    val isBlockStart: Boolean,
    val isBlockEnd: Boolean,
)

/**
 * v1.5.3: a block's '\n' (a `<br>`) where a page cuts it is not drawn, like the separator between blocks: a page
 * fragment neither ends with an empty line nor starts with one. Offsets stay chapter offsets, so a fragment-local
 * offset still maps by `chapterOffset - start`.
 */
internal fun drawnEnd(text: String, start: Int, end: Int): Int = if (end > start && text[end - 1] == '\n') end - 1 else end

/** The other side of [drawnEnd]: a fragment that would open on a '\n' starts after it. */
internal fun drawnStart(text: String, start: Int, end: Int): Int = if (start < end && text[start] == '\n') start + 1 else start

/**
 * The blocks' portions shown on [slice], in order. Text between blocks (absorbed by the slice) is not rendered.
 * Empty blocks are skipped, as the paginator gives them no space.
 */
fun pageFragments(chapter: ChapterText, slice: PageSlice): List<PageFragment> {
    val blocks = chapter.blocks
    if (blocks.isEmpty() || slice.endCharOffset <= slice.startCharOffset) return emptyList()
    // First block that ends after the slice start (blocks are in text order).
    var lo = 0
    var hi = blocks.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (blocks[mid].end <= slice.startCharOffset) lo = mid + 1 else hi = mid
    }
    val out = ArrayList<PageFragment>()
    for (i in lo until blocks.size) {
        val b = blocks[i]
        if (b.start >= slice.endCharOffset) break
        val start = drawnStart(chapter.text, maxOf(b.start, slice.startCharOffset), b.end)
        val end = minOf(b.end, slice.endCharOffset)
        val shownEnd = drawnEnd(chapter.text, start, end)
        if (start < shownEnd) out += PageFragment(i, start, shownEnd, isBlockStart = start == b.start, isBlockEnd = end == b.end)
    }
    return out
}
