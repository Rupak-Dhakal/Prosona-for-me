package app.dinle.ui.reader.paging

import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.ChapterText

/**
 * Splits a chapter into pages (spec §3.2). Pure and deterministic: the same chapter, geometry and measurer always give
 * the same slices, so a re-pagination after a font, size or viewport change is reproducible and the anchor offset
 * (§3.3) lands through [pageIndexFor].
 *
 * Blocks go top-down, [PageGeometry.blockGapPx] apart on a page (none above a page's first block). A block that does
 * not fit is split at a line start; the fragment actually drawn, `text[s, cut)`, is measured on its own and backed off
 * if its line breaking makes it taller than the room left (`LineBreak.Paragraph` breaks a substring differently from
 * the whole paragraph). The rest of the block continues on the next page and is measured as its own string. A line
 * taller than a page gets a page of its own, so every page has text and the loop always advances.
 *
 * Complexity: a block is never re-measured whole per line. Each page measures one prefix window of what is left of
 * its block, sized from the previous page (about twice its chars, doubled only while the window does not reach past
 * the page), plus at most [LINEAR_REFITS] + log2(lines) re-measures of its own fragment. Measured chars are therefore
 * O(n) for an n-char chapter, with a small constant, whatever the paragraph lengths.
 *
 * Holds no state between calls; it is exactly as thread-safe as its [measurer] (a Compose `TextMeasurer` is not, so
 * one pass at a time per measurer).
 */
class ChapterPaginator(private val measurer: BlockMeasurer) {

    fun paginate(chapter: ChapterText, geometry: PageGeometry): List<PageSlice> {
        val text = chapter.text
        // No blocks: one page holding whatever text there is; PageSlice(0, 0) only for a truly empty chapter.
        if (text.isEmpty() || chapter.blocks.none { it.end > it.start }) return listOf(PageSlice(0, text.length))
        val breaks = Run(text, geometry, measurer).layOut(chapter.blocks)
        return List(breaks.size) { i -> PageSlice(breaks[i], if (i + 1 < breaks.size) breaks[i + 1] else text.length) }
    }

    /** The state of one pagination pass. [breaks] holds each page's start offset; page 0 starts at 0. */
    private class Run(val text: String, val geometry: PageGeometry, val measurer: BlockMeasurer) {
        val breaks: ArrayList<Int> = arrayListOf(0)
        var pageIndex = 0
        var used = 0f
        var hasContent = false
        var windowHint = INITIAL_WINDOW_CHARS

        /** Defensive cap: each iteration places a fragment or opens a page that then places one, so ~2 per page. */
        val maxIterations = 4L * text.length + 64
        var iterations = 0L

        fun layOut(blocks: List<Block>): List<Int> {
            for (block in blocks) {
                if (block.end <= block.start) continue // nothing to draw; its offset falls in a neighbouring slice
                if (!layOutBlock(block)) break
            }
            return breaks
        }

        /** False when the iteration guard tripped: the rest of the chapter stays on the current page. */
        private fun layOutBlock(block: Block): Boolean {
            val kind = block.kind
            val width = geometry.textWidthFor(kind)
            val extra = geometry.extraBottomFor(kind)
            var s = block.start
            var window: Window? = null
            while (s < block.end) {
                if (++iterations > maxIterations) return false
                val gap = if (hasContent) geometry.blockGapPx else 0f
                val avail = geometry.capacityOf(pageIndex) - used - gap
                val limit = avail - extra
                window = window?.takeIf { it.start == s && it.isUsableFor(block.end, limit) }
                    ?: measureWindow(s, block.end, kind, width, limit)
                val m = window.measured

                if (window.end == block.end && m.height + extra <= avail) {
                    // The rest of the block fits; the string measured is exactly the string drawn.
                    used += gap + m.height + extra
                    hasContent = true
                    return true
                }

                // Lines of the window that fit, never its last one (a whole block that fits returned above).
                val fitting = linesFitting(m, limit, maxLines = m.lineCount - 1)
                if (fitting == 0 && hasContent) {
                    // Not even one line fits below what is here: the block starts the next page (s is its start,
                    // since a split always opens a new page, so the gap before it stays on this page).
                    newPage(s)
                    continue
                }
                val cut = if (fitting == 0) forcedCut(window) else fitFragment(s, window, fitting, kind, width, limit)
                if (cut < 0) {
                    // No fragment of the block fits below what is here: start the block on the next page.
                    newPage(s)
                    continue
                }
                windowHint = ((cut - s) * 2).coerceAtLeast(MIN_WINDOW_CHARS)
                if (cut >= block.end) {
                    // A forced last line ends the block: the page is full, and the next block opens the next page
                    // at its own start, so the separator stays here like after any other block.
                    used = Float.POSITIVE_INFINITY
                    hasContent = true
                    return true
                }
                // v1.5.3: a cut on a <br>'s '\n' moves past it, so the next page never opens on an empty line.
                val next = pastLineBreak(cut)
                newPage(next)
                s = next
            }
            return true
        }

        private fun pastLineBreak(cut: Int): Int = if (cut < text.length && text[cut] == '\n') cut + 1 else cut

        /**
         * The longest fragment `text[s, s + lineStart(k))` that, measured alone, fits under [limit]; backs off one line
         * at a time for [LINEAR_REFITS] tries, then halves, so a measurer that breaks substrings very differently
         * still terminates quickly. Returns the cut offset; on an empty page always some cut (one line), otherwise -1
         * when nothing fits.
         */
        private fun fitFragment(s: Int, window: Window, fitting: Int, kind: BlockKind, width: Int, limit: Float): Int {
            val m = window.measured
            var k = fitting
            var attempt = 0
            while (k >= 1) {
                val cut = wordSafe(s, s + m.lineStart(k))
                if (cut > s) {
                    // Measured as drawn: without the '\n' a line start after a <br> leaves at the cut (drawnEnd).
                    val fragment = measurer.measure(text.substring(s, drawnEnd(text, s, cut)), kind, width)
                    if (fragment.height <= limit) return cut
                }
                k = if (attempt < LINEAR_REFITS) k - 1 else k / 2
                attempt++
            }
            return if (hasContent) -1 else forcedCut(window)
        }

        /**
         * With `Hyphens.Auto` a line can start inside a word (after an automatic hyphen). Drawn alone, the fragment
         * would end mid-word without the hyphen and the next page would start with a word stub, so the cut moves back
         * to that word's start. When the whole fragment is one word, the cut stays: progress beats typography.
         */
        private fun wordSafe(s: Int, cut: Int): Int {
            if (cut <= s || cut >= text.length) return cut
            if (!isInWord(text[cut - 1]) || !isInWord(text[cut])) return cut
            var i = cut - 1
            while (i > s && !text[i - 1].isWhitespace()) i--
            return if (i > s) i else cut
        }

        /** A Devanagari syllable often ends in a vowel sign, a virama or a joiner, none of which is a letter. */
        private fun isInWord(c: Char): Boolean = c.isLetterOrDigit() || c == '\u200C' || c == '\u200D' ||
            c.category == CharCategory.NON_SPACING_MARK || c.category == CharCategory.COMBINING_SPACING_MARK

        /** One line on a page of its own: the line is taller than the room a page offers. */
        private fun forcedCut(window: Window): Int {
            val m = window.measured
            for (line in 1 until m.lineCount) {
                val start = m.lineStart(line)
                if (start > 0) return window.start + start
            }
            return window.end // a single line (or a measurer that reports no line starts): the whole window
        }

        private fun newPage(at: Int) {
            // Cuts are strictly increasing by construction; the check keeps every slice non-empty regardless.
            if (at > breaks.last() && at < text.length) {
                breaks += at
                pageIndex++
            }
            used = 0f
            hasContent = false
        }

        /**
         * Measures a prefix of `text[s, end)` large enough to decide this page: either all of it, or a prefix that
         * overflows [limit] with at least two lines to spare, so the lines that fit are never near the prefix's
         * artificial end (where a truncated word could break differently). Grows by doubling.
         */
        private fun measureWindow(s: Int, end: Int, kind: BlockKind, width: Int, limit: Float): Window {
            var len = windowHint.coerceAtLeast(MIN_WINDOW_CHARS)
            while (true) {
                val e = if (end - s <= len) end else wordEnd(s + len, end)
                val window = Window(s, e, measurer.measure(text.substring(s, e), kind, width))
                if (window.isUsableFor(end, limit)) return window
                len = (e - s).toLong().times(2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            }
        }

        /** Moves a window end forward to the next whitespace (bounded), so the prefix rarely ends inside a word. */
        private fun wordEnd(from: Int, end: Int): Int {
            val bound = minOf(end, from + WORD_SNAP_CHARS)
            var i = from
            while (i < bound && !text[i].isWhitespace()) i++
            return i
        }
    }

    private class Window(val start: Int, val end: Int, val measured: MeasuredText) {
        fun isUsableFor(blockEnd: Int, limit: Float): Boolean {
            if (end == blockEnd) return true
            val n = measured.lineCount
            return n >= 3 && measured.lineBottom(n - 3) > limit
        }
    }

    private companion object {
        /** About two pages of text at a phone's default size; adapts to the real page after the first split. */
        const val INITIAL_WINDOW_CHARS = 4096
        const val MIN_WINDOW_CHARS = 256
        const val WORD_SNAP_CHARS = 64
        const val LINEAR_REFITS = 4

        /** Lines `0 until k` fit under [limit]: the largest such k in [0, maxLines] (line bottoms never decrease). */
        fun linesFitting(m: MeasuredText, limit: Float, maxLines: Int): Int {
            var lo = 0
            var hi = maxLines.coerceAtMost(m.lineCount).coerceAtLeast(0)
            while (lo < hi) {
                val mid = (lo + hi + 1) ushr 1
                if (m.lineBottom(mid - 1) <= limit) lo = mid else hi = mid - 1
            }
            return lo
        }
    }
}
