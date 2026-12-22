package app.dinle.core.pdf

import app.dinle.core.text.ArabicText
import kotlin.math.abs

/**
 * One glyph as the page shows it, in the units of [PdfTextSpan]; blank for a space. [actual]: the file itself says what the
 * glyph stands for (`/ActualText`), in reading order, where [text] otherwise is what the glyph looks like.
 */
data class PdfGlyph(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val fontSize: Float,
    val isBold: Boolean = false,
    val actual: Boolean = false,
)

/**
 * v1.8.0: a PDF holds Arabic as it is painted: the last letter of a line first (or glyph by glyph from the right), often as
 * shaped glyphs (`ﻼ`), and the harakat as glyphs of their own. A book needs the order it is read in.
 *
 * Two steps, because a line is only complete in [PdfLayoutAnalyzer]: [spans] writes runs of glyphs down strictly from left
 * to right, one character at a time, and [logical] turns a whole line written like that around, leaving its Latin words
 * and its numbers as they stand.
 */
object RtlPdfText {
    private const val MIRRORED = "()[]{}<>«»‹›"
    private const val LINE_ENDS = ".!?؟،؛:"
    private const val NUMBER_JOINERS = ".,:/٫٬"

    /** An English line in an Arabic book: at least this many Latin letters for each Arabic one. */
    private const val LATIN_LINE = 3

    // Shares of the font size.
    private const val BASELINE_JUMP = 0.2f
    private const val RUN_GAP = 0.8f
    private const val SIZE_RATIO = 1.15f
    private const val MARK_REACH = 0.9f

    /** A gap that reads as a space; a page that draws its spaces also has wide kerning, after `ر` above all. */
    private const val SPACE_GAP = 0.2f
    private const val DRAWN_SPACE_GAP = 0.45f

    fun isRtlLetter(c: Char): Boolean = Character.getDirectionality(c).let {
        it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
    }

    fun hasRtl(text: String): Boolean = text.any(::isRtlLetter)

    /** The runs of a page in the order they stand, top to bottom and left to right; [PdfTextSpan.text] is for [logical]. */
    fun spans(glyphs: List<PdfGlyph>): List<PdfTextSpan> {
        val (marks, bases) = glyphs.filter { it.text.isNotEmpty() && it.x.isFinite() && it.y.isFinite() }
            .map { it.copy(text = unfold(it.text)) }
            .partition { isMarks(it.text) }
        val over = marks.groupBy { mark -> baseOf(mark, bases) }
        val letters = bases.mapIndexed { i, g ->
            // Harakat go left of their letter, the last one first, so that turning the line puts them behind it in order.
            val written = if (g.actual || g.text.length > 1) turn(g.text) else g.text
            g.copy(text = over[i].orEmpty().joinToString("") { it.text }.reversed() + written)
        }
        val spaceGap = if (letters.any { it.text.isBlank() }) DRAWN_SPACE_GAP else SPACE_GAP
        return rows(letters).flatMap { row -> runs(row.sortedBy { it.x + it.width / 2 }, spaceGap) }
    }

    private fun rows(glyphs: List<PdfGlyph>): List<List<PdfGlyph>> {
        val rows = ArrayList<MutableList<PdfGlyph>>()
        for (g in glyphs.sortedBy { it.y }) {
            val row = rows.lastOrNull()
            if (row != null && g.y - row.first().y <= BASELINE_JUMP * maxOf(g.fontSize, row.first().fontSize)) row += g else rows += mutableListOf(g)
        }
        return rows
    }

    private fun runs(row: List<PdfGlyph>, spaceGap: Float): List<PdfTextSpan> {
        val out = ArrayList<PdfTextSpan>()
        val text = StringBuilder()
        var first: PdfGlyph? = null
        var end = 0f
        var height = 0f
        var space = false

        fun flush() {
            first?.let { out += PdfTextSpan(text.toString(), it.x, it.y, end - it.x, height, it.fontSize, it.isBold) }
            text.setLength(0)
            first = null
        }
        for (g in row) {
            if (g.text.isBlank()) {
                space = true
                continue
            }
            val head = first
            val size = maxOf(g.fontSize, head?.fontSize ?: 0f)
            if (head != null) {
                val gap = g.x - end
                val split = gap > RUN_GAP * size || g.isBold != head.isBold || size > SIZE_RATIO * minOf(g.fontSize, head.fontSize)
                if (split) flush() else if (space || gap > spaceGap * size) text.append(' ')
            }
            if (first == null) {
                first = g
                end = g.x
                height = 0f
            }
            text.append(g.text)
            end = maxOf(end, g.x + g.width)
            height = maxOf(height, g.height)
            space = false
        }
        flush()
        return out
    }

    /** The index of the letter [mark] is written over: the nearest one on its line, by the middle of both. */
    private fun baseOf(mark: PdfGlyph, bases: List<PdfGlyph>): Int? {
        val at = mark.x + mark.width / 2
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        bases.forEachIndexed { i, base ->
            if (base.text.isBlank() || abs(base.y - mark.y) > MARK_REACH * base.fontSize) return@forEachIndexed
            val outside = maxOf(base.x - at, at - (base.x + base.width), 0f)
            val distance = outside * OUTSIDE + abs(at - (base.x + base.width / 2)) + abs(base.y - mark.y)
            if (distance < bestDistance) {
                best = i
                bestDistance = distance
            }
        }
        return best
    }

    /** [visual], a whole line as it stands from left to right, in reading order. */
    fun logical(visual: String): String {
        // ".London" alone on a line: the mark that ends a right-to-left line is its leftmost character.
        if (!hasRtl(visual)) return if (visual.length > 1 && visual[0] in LINE_ENDS) visual.drop(1).trimStart() + visual.first() else visual
        val rtl = visual.count(::isRtlLetter)
        val latin = visual.count { it.isLetter() && !isRtlLetter(it) }
        return if (latin >= LATIN_LINE * rtl) latinLine(visual) else facing(turn(visual))
    }

    /**
     * Whether a bracket's code is the one it shows or the one it means differs from producer to producer, and even from
     * font to font. Its place does not: an opening one stands against the word after it, a closing one behind the word.
     */
    private fun facing(line: String): String {
        if (line.none { it in MIRRORED }) return line
        val out = StringBuilder(line)
        for (i in line.indices) {
            val at = MIRRORED.indexOf(line[i])
            if (at < 0) continue
            val afterWord = i > 0 && !line[i - 1].isWhitespace()
            val beforeWord = i < line.lastIndex && (line[i + 1].isLetterOrDigit() || ArabicText.isMark(line[i + 1]))
            if (!afterWord && beforeWord) out[i] = MIRRORED[at and 1.inv()]
            if (afterWord && !beforeWord && line[i - 1] !in MIRRORED) out[i] = MIRRORED[at or 1]
        }
        return out.toString()
    }

    private fun isMarks(text: String): Boolean = text.isNotEmpty() && text.all { ArabicText.isMark(it) }

    private fun unfold(text: String): String =
        if (text.none(ArabicText::isPresentationForm)) text else text.map(ArabicText::unfold).joinToString("")

    /** Right to left, except that each left-to-right run (Latin words, with the numbers after them; a number) keeps its order. */
    private fun turn(line: String): String = buildString(line.length) {
        var i = line.length
        while (i > 0) {
            val c = line[i - 1]
            if (!isLtr(c)) {
                append(mirror(c))
                i--
                continue
            }
            val start = ltrRunStart(line, i)
            append(line, start, i)
            i = start
        }
    }

    /** Where the left-to-right run that ends at [end] begins: as far left as Latin letters reach, else the number's start. */
    private fun ltrRunStart(line: String, end: Int): Int {
        var start = end
        while (start > 0) {
            val c = line[start - 1]
            if (isLtr(c) || (c in NUMBER_JOINERS && start >= 2 && isLtr(line[start - 2]) && start < end)) start-- else break
        }
        // Neutral characters between Latin letters belong to them: "New York, 1999".
        var i = start
        while (i > 0 && !isRtlLetter(line[i - 1])) {
            i--
            if (line[i].isLetter()) start = i
        }
        return start
    }

    private fun latinLine(line: String): String {
        val first = line.indexOfFirst(::isRtlLetter)
        var end = first
        for (i in first until line.length) {
            if (isRtlLetter(line[i])) end = i + 1 else if (line[i].isLetter()) break
        }
        // A mark stands left of its letter, so the run may begin with one.
        var start = first
        while (start > 0 && ArabicText.isMark(line[start - 1])) start--
        val rest = line.substring(end)
        return line.substring(0, start) + turn(line.substring(start, end)) + if (hasRtl(rest)) latinLine(rest) else rest
    }

    private fun isLtr(c: Char): Boolean = c.isDigit() || (c.isLetter() && !isRtlLetter(c)) ||
        c in '\u0300'..'\u036F'

    private fun mirror(c: Char): Char = MIRRORED.indexOf(c).let { if (it < 0) c else MIRRORED[it xor 1] }

    private const val OUTSIDE = 10f
}
