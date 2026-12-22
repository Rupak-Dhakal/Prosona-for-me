package app.dinle.core.pdf

import kotlin.math.abs
import kotlin.math.floor

/** What a laid-out line is, as [PdfLayoutAnalyzer] reads it. */
enum class PdfLineRole { BODY, HEADING, TABLE_ROW, FOOTNOTE }

/**
 * One line of a page in reading order. [breakBefore]: for body text, a paragraph may start here (a vertical gap, a
 * first-line indent, a new region of the page); for a footnote, a new note starts here.
 */
data class PdfLayoutLine(val text: String, val role: PdfLineRole, val breakBefore: Boolean)

/**
 * v1.6.2: reads a page's [PdfPageLayout] into lines in reading order. Pure geometry over the spans, so the result is a
 * deterministic function of the PDF bytes. All lengths are relative to the document's body font size (the
 * letter-weighted median over every page), so the rules hold at any page size.
 *
 * Per page:
 * 1. Spans whose baselines lie within [ROW_TOLERANCE] of a line height form a row.
 * 2. Bottom footnotes: the rows below the last body-size row, if all of them are at most [FOOTNOTE_SIZE] of the body
 *    font and they sit [GAP_BREAK] line steps below it or start with a note marker. Superscript markers in the body
 *    that match a note on the page are dropped.
 * 3. Running headers and footers (rows set off by a [GAP_BREAK] gap at either end) stay first and last, where
 *    [PdfTextCleaner]'s furniture rule looks for them. A row set off like that which belongs to the columns (a
 *    subheading at the head of each column, the separated last line of a column that is not the last) stays with them.
 * 4. Columns: an empty corridor at least [CORRIDOR] wide that few rows cross, with prose on both sides, side by side
 *    (an epigraph set above narrower prose is not a column). Each band of rows between full-width rows is read column
 *    by column.
 * 5. Tables: two or more consecutive lines split into aligned cells by gaps of at least [TABLE_GAP]; a row reads as
 *    its cells joined with " · ".
 * 6. Headings: short lines that do not end a sentence, in a font at least [HEADING_SIZE] of the body, or bold after a
 *    gap.
 *
 * v1.8.0: a right-to-left book's page is mirrored first, so "left" below means the side its lines start on: its columns,
 * indents, table cells and note markers are read from the right, and each line's text goes through [RtlPdfText].
 */
object PdfLayoutAnalyzer {
    /** Spans on one row: baselines within this share of the row's line height. */
    const val ROW_TOLERANCE: Float = 0.45f
    private const val ROW_SIZE_CAP = 1.25f

    /** A vertical gap of this many line steps separates a paragraph, the footnote area or a running header. */
    const val GAP_BREAK: Float = 1.4f

    /** A column corridor is at least this many body sizes wide. */
    const val CORRIDOR: Float = 1.5f
    private const val CROSS_DIVISOR = 5 // at most a fifth of the rows may cross a corridor
    private const val MAX_CORRIDORS = 2 // three columns at most; more is a table or a form
    private const val MIN_COLUMN_ROWS = 4
    private const val MIN_COLUMN_LINES = 2
    private const val PROSE_MIN_WORDS = 4
    private const val MAX_BINS = 2000f

    /** Footnote text is at most this share of the body size. */
    const val FOOTNOTE_SIZE: Float = 0.86f

    /** Table cells are separated by gaps of at least this many body sizes. */
    const val TABLE_GAP: Float = 2.0f
    private const val TABLE_ALIGN = 0.75f

    /** A heading's font is at least this share of the body size (or it is bold after a gap). */
    const val HEADING_SIZE: Float = 1.18f
    private const val HEADING_MAX_WORDS = 12
    private const val HEADING_MAX_CHARS = 100
    private const val HEADING_MAX_LINES = 3
    private const val HEADING_LINE_GAP = 1.6f

    private const val INDENT = 0.8f
    private const val SPACE_GAP = 0.12f
    private const val MAX_MARGIN_ROWS = 2

    /** A column's head line starts within this many body sizes of the column's left edge. */
    private const val COLUMN_EDGE = 2f

    private const val DEFAULT_BODY = 10f
    private const val STEP_FALLBACK = 1.2f

    private const val TABLE_SEPARATOR = " · "
    private const val NO_SPACE_BEFORE = ".,;:!?)]}”’»%"
    private const val CLOSERS = "”\"’'»)]}"
    private const val SENTENCE_ENDS = ".!?…:;,"
    private const val RTL_SENTENCE_ENDS = "؟،؛"
    // As they stand on the page: "(" is where a right-to-left bracket closes.
    private const val RTL_NO_SPACE_BEFORE = ".,;:!?،؛؟([{«%٪"
    /** Android's `\d` takes the digits of every script, the JVM's only ASCII: the same pages must read alike on both. */
    internal const val DIGIT: String = "[\\d٠-٩۰-۹]"
    private val markerText = Regex("^(?:$DIGIT{1,3}|[*†‡§¶]{1,3})$")
    private val markerLead = Regex("^[\\[(]?($DIGIT{1,3}|[*†‡§¶]{1,3})[\\])]?[.)]?\\s+\\S")
    private val furnitureToken = Regex("(?i)\\b(?:$DIGIT{1,4}|[ivxlcdm]{1,7})\\b")

    /** One line per page in reading order; null for a page with no layout or no visible text (read as plain text). */
    fun analyze(pages: List<PdfPageLayout?>, rtl: Boolean = false): List<List<PdfLayoutLine>?> {
        val read = if (rtl) pages.map { it?.let(::mirrored) } else pages
        val body = bodyFontSize(read)
        return read.map { layout ->
            layout?.takeIf { l -> l.spans.any { it.text.isNotBlank() } }?.let { page(it, body, rtl) }
        }
    }

    private fun mirrored(page: PdfPageLayout): PdfPageLayout =
        page.copy(spans = (page.rtlSpans ?: page.spans).map { it.copy(x = page.width - it.x - (if (it.width.isFinite()) it.width else 0f)) })

    /** The letter-weighted median font size over every page: what most of the text is set in. */
    fun bodyFontSize(pages: List<PdfPageLayout?>): Float {
        val sizes = ArrayList<Pair<Float, Int>>()
        for (page in pages) page?.spans?.forEach { s ->
            val n = letters(s.text)
            if (n > 0 && s.fontSize.isFinite() && s.fontSize > 0f) sizes += s.fontSize to n
        }
        return if (sizes.isEmpty()) DEFAULT_BODY else weightedMedian(sizes)
    }

    // ---- page ----

    private fun page(layout: PdfPageLayout, body: Float, rtl: Boolean): List<PdfLayoutLine> {
        val rows = rows(usable(layout.spans, body), body, rtl)
        if (rows.isEmpty()) return emptyList()
        val step = step(rows, body, STEP_FALLBACK * body)
        val width = rows.maxOf { it.x1 } - rows.minOf { it.x0 }

        val notes = footnoteRows(rows, body, step, width)
        val markers = notes.mapNotNullTo(HashSet()) { noteMarker(rows[it]) }
        val rest = rows.filterIndexed { i, _ -> i !in notes }
            .let { kept -> if (markers.isEmpty()) kept else kept.mapNotNull { dropMarkers(it, markers) } }

        var top = 0
        while (top < MAX_MARGIN_ROWS && top + 1 < rest.size && rest[top + 1].y - rest[top].y >= GAP_BREAK * step) top++
        var bottom = rest.size
        while (rest.size - bottom < MAX_MARGIN_ROWS && bottom - 1 > top &&
            rest[bottom - 1].y - rest[bottom - 2].y >= GAP_BREAK * step
        ) bottom--
        // A gap alone does not make a margin row: one that heads or ends the columns goes back to them, so neither are
        // two column heads read as one line nor a column's last line read after the next column.
        val cuts = columns(rest.subList(top, bottom), body)
        if (cuts.isNotEmpty()) {
            val lefts = columnLefts(rest.subList(top, bottom), cuts, body)
            top = (0 until top).firstOrNull { headsColumns(rest[it], cuts, lefts, body) } ?: top
            bottom = (bottom until rest.size).lastOrNull { i ->
                headsColumns(rest[i], cuts, lefts, body) || endsInnerColumn(rest[i], cuts, body, width)
            }?.plus(1) ?: bottom
        }

        val out = ArrayList<PdfLayoutLine>()
        out += flowLines(rest.subList(0, top), body, step, tables = false, region = true)
        for (flow in bandFlows(rest.subList(top, bottom), body)) out += flowLines(flow.lines, body, step, tables = true, flow.region)

        // Footers and footnotes last, top to bottom, so the page's final lines are still its furniture.
        val tail = rest.subList(bottom, rest.size).map { it to false } + notes.map { rows[it] to true }
        for ((line, note) in tail.sortedBy { it.first.y }) {
            out += if (note) {
                PdfLayoutLine(line.text, PdfLineRole.FOOTNOTE, breakBefore = noteMarker(line) != null)
            } else {
                PdfLayoutLine(line.text, PdfLineRole.BODY, breakBefore = true)
            }
        }
        return out.filter { it.text.isNotEmpty() }
    }

    private fun usable(spans: List<PdfTextSpan>, body: Float): List<PdfTextSpan> = spans.mapNotNull { s ->
        if (s.text.isBlank() || !s.x.isFinite() || !s.y.isFinite()) return@mapNotNull null
        val size = when {
            s.fontSize.isFinite() && s.fontSize > 0f -> s.fontSize
            s.height.isFinite() && s.height > 0f -> s.height
            else -> body
        }
        val width = if (s.width.isFinite()) s.width.coerceAtLeast(0f) else 0f
        s.copy(text = s.text.replace('\n', ' ').replace('\r', ' '), width = width, fontSize = size)
    }

    // ---- rows ----

    private class Line(spans: List<PdfTextSpan>, val rtl: Boolean) {
        val spans: List<PdfTextSpan> = spans.sortedWith(compareBy({ it.x }, { it.y }))
        val x0: Float = this.spans.minOf { it.x }
        val x1: Float = this.spans.maxOf { it.x + it.width }
        val letters: Int = this.spans.sumOf { letters(it.text) }

        /** The baseline of the run with the most letters: a raised marker or a subscript does not move the line. */
        val y: Float = this.spans.maxByFirst { letters(it.text) }.y
        val size: Float = weightedMedian(this.spans.map { it.fontSize to maxOf(1, letters(it.text)) })
        val bold: Boolean = letters > 0 && this.spans.filter { it.isBold }.sumOf { letters(it.text) } * 10 >= letters * 9
        val text: String by lazy { joinRuns(this.spans, rtl) }
        val words: Int get() = text.split(' ').count { it.isNotEmpty() }
    }

    private fun rows(spans: List<PdfTextSpan>, body: Float, rtl: Boolean): List<Line> {
        val groups = ArrayList<MutableList<PdfTextSpan>>()
        var refY = 0f
        var refLetters = -1
        var maxSize = 0f
        for (s in spans.sortedWith(compareBy({ it.y }, { it.x }))) {
            val tolerance = ROW_TOLERANCE * minOf(maxOf(maxSize, s.fontSize), ROW_SIZE_CAP * body)
            val cur = groups.lastOrNull()
            if (cur != null && abs(s.y - refY) <= tolerance) {
                cur += s
                maxSize = maxOf(maxSize, s.fontSize)
                if (letters(s.text) > refLetters) {
                    refY = s.y
                    refLetters = letters(s.text)
                }
            } else {
                groups += mutableListOf(s)
                refY = s.y
                refLetters = letters(s.text)
                maxSize = s.fontSize
            }
        }
        return groups.map { Line(it, rtl) }
    }

    /** The usual baseline-to-baseline distance of [lines]; [fallback] when they give none. */
    private fun step(lines: List<Line>, body: Float, fallback: Float): Float {
        val deltas = (1 until lines.size).map { lines[it].y - lines[it - 1].y }
            .filter { it >= 0.8f * body && it <= 3f * body }
            .sorted()
        return if (deltas.isEmpty()) fallback else deltas[(deltas.size - 1) / 2]
    }

    // ---- footnotes ----

    /**
     * The rows of the page's bottom footnote area: below the last body-size row, every one at most [FOOTNOTE_SIZE] of
     * the body font, and set [GAP_BREAK] steps below the body or opened by a marker. A short trailing row with a
     * number (a page number, a footer) set off by a gap is skipped, so it stays page furniture.
     */
    private fun footnoteRows(rows: List<Line>, body: Float, step: Float, width: Float): IntRange {
        var end = rows.size
        var skipped = 0
        while (skipped < MAX_MARGIN_ROWS && end >= 2 && furnitureLike(rows[end - 1], width) &&
            rows[end - 1].y - rows[end - 2].y >= GAP_BREAK * step
        ) {
            end--
            skipped++
        }
        var start = end
        while (start > 0 && rows[start - 1].size <= FOOTNOTE_SIZE * body) start--
        if (start == 0 || start == end) return IntRange.EMPTY
        val gap = rows[start].y - rows[start - 1].y
        return if (gap >= GAP_BREAK * step || noteMarker(rows[start]) != null) start until end else IntRange.EMPTY
    }

    private fun furnitureLike(row: Line, width: Float): Boolean =
        row.x1 - row.x0 <= 0.5f * width && row.text.length <= 40 && furnitureToken.containsMatchIn(row.text)

    /** The marker that opens a footnote line ("1", "*", "[2]", a raised "3"), or null. */
    private fun noteMarker(row: Line): String? {
        val first = row.spans.first()
        val token = first.text.trim().trim('[', ']', '(', ')', '.')
        val raised = first.y < row.y - 0.15f * row.size || first.fontSize <= 0.8f * row.size
        if (raised && row.spans.size > 1 && markerText.matches(token)) return token
        return markerLead.find(row.text)?.groupValues?.get(1)
    }

    /** [row] without raised or small runs that repeat a marker of this page's notes; null when nothing is left. */
    private fun dropMarkers(row: Line, markers: Set<String>): Line? {
        val kept = row.spans.filterNot { s ->
            (s.y < row.y - 0.15f * row.size || s.fontSize <= FOOTNOTE_SIZE * row.size) && s.text.trim() in markers
        }
        return when {
            kept.size == row.spans.size -> row
            kept.isEmpty() -> null
            else -> Line(kept, row.rtl)
        }
    }

    // ---- columns ----

    private class Flow(val lines: List<Line>, val region: Boolean)

    /** The band in reading order: full-width rows as they come, and each run of split rows column by column. */
    private fun bandFlows(band: List<Line>, body: Float): List<Flow> {
        val cuts = columns(band, body)
        if (cuts.isEmpty()) return if (band.isEmpty()) emptyList() else listOf(Flow(band, region = true))
        val flows = ArrayList<Flow>()
        var i = 0
        while (i < band.size) {
            val full = crosses(band[i], cuts)
            var j = i
            while (j < band.size && crosses(band[j], cuts) == full) j++
            if (full) {
                flows += Flow(band.subList(i, j), region = true)
            } else {
                var first = true
                for (c in 0..cuts.size) {
                    val lines = band.subList(i, j).mapNotNull { columnPart(it, cuts, c) }
                    if (lines.isEmpty()) continue
                    // Text runs on from the foot of one column to the head of the next: no forced break between them.
                    flows += Flow(lines, region = first)
                    first = false
                }
            }
            i = j
        }
        return flows
    }

    /** The centres of the band's column corridors, left to right; empty for a single column. */
    private fun columns(band: List<Line>, body: Float): List<Float> {
        if (band.size < MIN_COLUMN_ROWS) return emptyList()
        val minX = band.minOf { it.x0 }
        val range = band.maxOf { it.x1 } - minX
        if (!(range > 2 * CORRIDOR * body)) return emptyList()
        val bin = maxOf(1f, range / MAX_BINS)
        val n = floor(range / bin).toInt() + 1
        fun binOf(x: Float): Int = floor((x - minX) / bin).toInt().coerceIn(0, n - 1)

        // How many rows put text over each slice of the page's width (each row counted once per slice).
        val cover = IntArray(n)
        for (row in band) {
            var marked = -1
            for (s in row.spans) {
                val b = binOf(s.x + s.width)
                for (k in maxOf(binOf(s.x), marked + 1)..b) cover[k]++
                if (b > marked) marked = b
            }
        }
        val maxCross = band.size / CROSS_DIVISOR
        val mids = ArrayList<Float>()
        var k = 0
        while (k < n) {
            if (cover[k] > maxCross) {
                k++
                continue
            }
            var e = k
            while (e + 1 < n && cover[e + 1] <= maxCross) e++
            // Text on both sides: an open right margin of short lines (dialogue, verse) is not a corridor.
            if (k > 0 && e < n - 1 && (e - k + 1) * bin >= CORRIDOR * body) mids += minX + (k + e + 1) * bin / 2
            k = e + 1
        }
        if (mids.isEmpty() || mids.size > MAX_CORRIDORS) return emptyList()
        // Every column holds prose: a table's short cells are read row by row instead.
        val split = band.filterNot { crosses(it, mids) }
        val parts = (0..mids.size).map { c -> split.mapNotNull { columnPart(it, mids, c) } }
        for (lines in parts) {
            val words = lines.map { it.words }.sorted()
            if (words.size < MIN_COLUMN_LINES || words[(words.size - 1) / 2] < PROSE_MIN_WORDS) return emptyList()
        }
        // Columns stand side by side: text one above the other (a right-set epigraph over narrower prose) is one column.
        for (c in 0 until mids.size) if (!sideBySide(parts[c], parts[c + 1])) return emptyList()
        return mids
    }

    /** At least [MIN_COLUMN_LINES] lines of one of [a] and [b] lie within the other's vertical span. */
    private fun sideBySide(a: List<Line>, b: List<Line>): Boolean {
        fun within(lines: List<Line>, span: List<Line>): Int {
            val top = span.minOf { it.y }
            val bottom = span.maxOf { it.y }
            return lines.count { it.y in top..bottom }
        }
        return maxOf(within(a, b), within(b, a)) >= MIN_COLUMN_LINES
    }

    /** Each column's left edge in [band] ([flowLeft] of its lines), left to right. */
    private fun columnLefts(band: List<Line>, cuts: List<Float>, body: Float): List<Float> {
        val split = band.filterNot { crosses(it, cuts) }
        return (0..cuts.size).map { c ->
            val lines = split.mapNotNull { columnPart(it, cuts, c) }
            if (lines.isEmpty()) Float.NaN else flowLeft(lines, body)
        }
    }

    /**
     * Whether [row] puts text in two or more columns without crossing a corridor, every part after the first starting
     * at its column's left edge: the columns' own head (or foot) lines, such as a subheading over each. A running
     * header split by the gutter ("Journal of X ... 5") has its right part set elsewhere and stays page furniture.
     */
    private fun headsColumns(row: Line, cuts: List<Float>, lefts: List<Float>, body: Float): Boolean {
        if (crosses(row, cuts)) return false
        val parts = (0..cuts.size).mapNotNull { c -> columnPart(row, cuts, c)?.let { c to it } }
        return parts.size >= 2 && parts.drop(1).all { (c, part) -> abs(part.x0 - lefts[c]) <= COLUMN_EDGE * body }
    }

    /**
     * Whether [row] is a line of body text wholly inside a column that is not the last: the separated last line of that
     * column, which is read before the next column, not after the page's columns as a footer would be.
     */
    private fun endsInnerColumn(row: Line, cuts: List<Float>, body: Float, width: Float): Boolean =
        !crosses(row, cuts) && row.x1 <= cuts.last() && row.size > FOOTNOTE_SIZE * body && row.size < HEADING_SIZE * body &&
            !furnitureLike(row, width)

    private fun crosses(row: Line, cuts: List<Float>): Boolean =
        row.spans.any { s -> cuts.any { mid -> s.x < mid && s.x + s.width > mid } }

    private fun columnPart(row: Line, cuts: List<Float>, column: Int): Line? {
        val lo = if (column == 0) Float.NEGATIVE_INFINITY else cuts[column - 1]
        val hi = if (column == cuts.size) Float.POSITIVE_INFINITY else cuts[column]
        val spans = row.spans.filter { s -> (s.x + s.width / 2).let { it >= lo && it < hi } }
        return if (spans.isEmpty()) null else Line(spans, row.rtl)
    }

    // ---- lines of one flow ----

    private fun flowLines(lines: List<Line>, body: Float, pageStep: Float, tables: Boolean, region: Boolean): List<PdfLayoutLine> {
        if (lines.isEmpty()) return emptyList()
        val step = step(lines, body, pageStep)
        val left = flowLeft(lines, body)
        val tableRows = if (tables) tableRows(lines, body) else emptySet()
        fun indented(i: Int): Boolean = lines[i].x0 - left >= INDENT * body

        val out = ArrayList<PdfLayoutLine>()
        var bodyUntil = 0
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val gapAbove = if (i > 0) line.y - lines[i - 1].y else null
            if (i in tableRows) {
                out += PdfLayoutLine(cells(line, body).joinToString(TABLE_SEPARATOR) { it.text }, PdfLineRole.TABLE_ROW, breakBefore = true)
                i++
                continue
            }
            if (i >= bodyUntil && opensHeading(line, body, gapAbove, step)) {
                var j = i + 1
                while (j < lines.size && j !in tableRows && continuesHeading(lines[j - 1], lines[j])) j++
                if (j - i <= HEADING_MAX_LINES) {
                    out += PdfLayoutLine(lines.subList(i, j).joinToString(" ") { it.text }, PdfLineRole.HEADING, breakBefore = true)
                    i = j
                    continue
                }
                // More large lines than a heading has: a passage set in a bigger font, read as body text.
                bodyUntil = j
            }
            val brk = (i == 0 && region) || (gapAbove != null && gapAbove >= GAP_BREAK * step) ||
                (indented(i) && (i == 0 || !indented(i - 1)))
            out += PdfLayoutLine(line.text, PdfLineRole.BODY, brk)
            i++
        }
        return out
    }

    /** The left edge most of [lines] start at (a first-line indent or a centred line does not move it). */
    private fun flowLeft(lines: List<Line>, body: Float): Float {
        val xs = lines.map { it.x0 }.sorted()
        var best = xs.first()
        var bestCount = 0
        var j = 0
        for (i in xs.indices) {
            // xs[i until j] start within half an em of xs[i].
            while (j < xs.size && xs[j] <= xs[i] + 0.5f * body) j++
            if (j - i > bestCount) {
                best = xs[i]
                bestCount = j - i
            }
        }
        return best
    }

    // ---- headings ----

    private fun opensHeading(line: Line, body: Float, gapAbove: Float?, step: Float): Boolean {
        if (!headingText(line)) return false
        val big = line.size >= HEADING_SIZE * body
        val boldAfterGap = line.bold && line.size >= 0.95f * body && (gapAbove == null || gapAbove >= GAP_BREAK * step)
        return big || boldAfterGap
    }

    private fun continuesHeading(prev: Line, next: Line): Boolean =
        headingText(next) && next.bold == prev.bold && abs(next.size - prev.size) <= 0.1f * prev.size &&
            next.y - prev.y <= HEADING_LINE_GAP * maxOf(prev.size, next.size)

    /** Short, with letters, and not a sentence (a short "Chapter 1." or "II." still is a heading). */
    private fun headingText(line: Line): Boolean {
        val text = line.text
        // A lone large letter is a drop cap, not a heading.
        if ((line.letters < 2 && text.none(Char::isDigit)) || text.length > HEADING_MAX_CHARS) return false
        val words = line.words
        if (words > HEADING_MAX_WORDS) return false
        val last = text.trimEnd { it in CLOSERS || it == ' ' }.lastOrNull() ?: return false
        if (line.rtl && last in RTL_SENTENCE_ENDS) return false
        return last !in SENTENCE_ENDS || (last == '.' && words <= 3)
    }

    // ---- tables ----

    private class Cell(val x0: Float, val x1: Float, val text: String)

    private fun cells(line: Line, body: Float): List<Cell> {
        val out = ArrayList<Cell>()
        var group = ArrayList<PdfTextSpan>()
        var end = Float.NEGATIVE_INFINITY
        for (s in line.spans) {
            if (group.isNotEmpty() && s.x - end >= TABLE_GAP * body) {
                out += cell(group, line.rtl)
                group = ArrayList()
            }
            group += s
            end = if (group.size == 1) s.x + s.width else maxOf(end, s.x + s.width)
        }
        if (group.isNotEmpty()) out += cell(group, line.rtl)
        return out.filter { it.text.isNotEmpty() }
    }

    private fun cell(spans: List<PdfTextSpan>, rtl: Boolean): Cell =
        Cell(spans.minOf { it.x }, spans.maxOf { it.x + it.width }, joinRuns(spans, rtl))

    /** Indices of [lines] that are table rows: runs of two or more multi-cell lines whose cells line up. */
    private fun tableRows(lines: List<Line>, body: Float): Set<Int> {
        val cells = lines.map { cells(it, body) }
        val out = HashSet<Int>()
        var i = 0
        while (i < lines.size) {
            if (cells[i].size < 2) {
                i++
                continue
            }
            var j = i + 1
            while (j < lines.size && cells[j].size >= 2 && aligned(cells[j - 1], cells[j], body)) j++
            if (j - i >= 2) for (k in i until j) out += k
            i = j
        }
        return out
    }

    /** At least two cells of [b] start (or, for right-aligned figures, end) where a cell of [a] does. */
    private fun aligned(a: List<Cell>, b: List<Cell>, body: Float): Boolean {
        val tolerance = TABLE_ALIGN * body
        return b.count { cb -> a.any { ca -> abs(ca.x0 - cb.x0) <= tolerance || abs(ca.x1 - cb.x1) <= tolerance } } >= 2
    }

    // ---- text ----

    /** Runs of one line left to right: a space where they stand apart, none before closing punctuation. */
    private fun joinRuns(spans: List<PdfTextSpan>, rtl: Boolean): String {
        if (rtl) return joinRtlRuns(spans)
        val sb = StringBuilder()
        var end = Float.NEGATIVE_INFINITY
        var size = 0f
        for (s in spans) {
            val t = s.text.trim()
            if (t.isEmpty()) continue
            if (sb.isNotEmpty() && s.x - end > SPACE_GAP * maxOf(size, s.fontSize) && t.first() !in NO_SPACE_BEFORE) sb.append(' ')
            sb.append(t)
            end = maxOf(end, s.x + s.width)
            size = s.fontSize
        }
        return sb.toString()
    }

    /**
     * The runs of a mirrored line, which come from the right of the page to its left: put back in the order of the page,
     * then read as one line, since a Latin title or a number may be spread over several runs.
     */
    private fun joinRtlRuns(spans: List<PdfTextSpan>): String {
        val visual = StringBuilder()
        var end = Float.NEGATIVE_INFINITY
        var size = 0f
        for (s in spans) {
            val t = s.text.trim()
            if (t.isEmpty()) continue
            if (visual.isNotEmpty() && s.x - end > SPACE_GAP * maxOf(size, s.fontSize) && t.last() !in RTL_NO_SPACE_BEFORE) visual.insert(0, ' ')
            visual.insert(0, t)
            end = maxOf(end, s.x + s.width)
            size = s.fontSize
        }
        return RtlPdfText.logical(visual.toString())
    }

    private fun letters(text: String): Int = text.count(Char::isLetter)

    /** The value at half the total weight, values ascending; stable for equal values. */
    private fun weightedMedian(values: List<Pair<Float, Int>>): Float {
        val sorted = values.sortedBy { it.first }
        val total = sorted.sumOf { it.second.toLong() }
        var acc = 0L
        for ((value, weight) in sorted) {
            acc += weight
            if (acc * 2 >= total) return value
        }
        return sorted.last().first
    }

    private inline fun <T> List<T>.maxByFirst(selector: (T) -> Int): T {
        var best = first()
        var bestValue = selector(best)
        for (item in this) {
            val v = selector(item)
            if (v > bestValue) {
                best = item
                bestValue = v
            }
        }
        return best
    }
}
