package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.RomanNumerals
import app.dinle.core.text.TextCleaner
import java.util.Locale

/**
 * One paragraph of a cleaned page. [open]: body text that does not end a sentence, so it may continue on the next
 * page. [standalone]: a short line kept on its own (a heading, a verse line, a scene break), never continued into.
 * [isolated] (v1.6.2): a table row or a footnote, never merged with a neighbour.
 */
data class PdfParagraph(
    val kind: BlockKind,
    val text: String,
    val open: Boolean,
    val standalone: Boolean = false,
    val isolated: Boolean = false,
)

/** [notes] (v1.6.2): the page's bottom footnotes, which [PdfTextCleaner.join] places after the body around them. */
data class PdfCleanPage(val pageIndex: Int, val paragraphs: List<PdfParagraph>, val notes: List<PdfParagraph> = emptyList()) {
    val letterCount: Int get() = paragraphs.sumOf { p -> p.text.count(Char::isLetter) } + notes.sumOf { p -> p.text.count(Char::isLetter) }
}

/**
 * v1.6 spec §3.2: turns a PDF's per-page text lines into reading paragraphs. PDF text is laid out, not structured:
 * every visual line ends in a break, words are hyphenated at line ends, and each page repeats its running header,
 * footer and page number. Everything here is a pure function of the page texts, so offsets are deterministic.
 *
 * v1.6.2: a page with a [PdfPageLayout] is read through [PdfLayoutAnalyzer] (columns, tables, headings, footnotes in
 * reading order); the same furniture and paragraph rules then apply to its lines. A page without one keeps the plain
 * path, unchanged.
 */
object PdfTextCleaner {
    /** Non-blank lines at each end of a page that can be page furniture (header/footer/page number). */
    private const val EDGE_LINES = 2

    /** A running header occurs on at least this many pages... */
    private const val MIN_REPEATS = 3

    /** ...and on at least 1/[REPEAT_FRACTION_DIVISOR] of the pages, or in a chain with gaps of at most [CHAIN_GAP]. */
    private const val REPEAT_FRACTION_DIVISOR = 4
    private const val CHAIN_GAP = 2

    /** A line shorter than this share of the page's typical line can end a paragraph (the last line of one). */
    private const val PARAGRAPH_END_RATIO = 0.75

    /** Standalone lines: at most this long and this share of the typical line. */
    private const val STANDALONE_MAX_CHARS = 60
    private const val STANDALONE_RATIO = 0.6
    private const val HEADING_MAX_WORDS = 8
    private const val TYPICAL_FLOOR = 40

    /** §3.2.8: below these, the document has no usable text layer. */
    const val MIN_TOTAL_LETTERS: Int = 32
    const val MIN_PAGE_LETTERS: Int = 16
    const val MIN_TEXT_PAGE_PERCENT: Int = 10

    private val ligatures: Map<Char, String> = mapOf(
        'ﬀ' to "ff", 'ﬁ' to "fi", 'ﬂ' to "fl", 'ﬃ' to "ffi", 'ﬄ' to "ffl", 'ﬅ' to "st", 'ﬆ' to "st",
    )
    private val spaceRun = Regex("[ \\t\\u00A0\\u2007\\u202F]+")
    private val control = Regex("[\\u0000-\\u0008\\u000B-\\u001F\\u007F]")

    private const val D = PdfLayoutAnalyzer.DIGIT

    /** "12", "- 12 -", "[xii]", "Page 12", "Sayfa 12", "12 / 300", "12 of 300". Group 1 is the number. */
    private fun pageNumberLine(words: String) = Regex(
        "^(?:(?:$words)\\s*)?[\\[(\\-–—]?\\s*($D{1,4}|[ivxlcdm]{1,7})\\s*[\\])\\-–—]?" +
            "(?:\\s*(?:/|of|\\|)\\s*$D{1,4})?$",
        RegexOption.IGNORE_CASE,
    )

    /** How a line of text is read in the book's script. Every language but Hindi and Arabic is [OTHER]. */
    internal enum class Script(
        val sentenceEnds: String = ".!?…:",
        /** A line that ends in one of these goes on in the next. */
        val runsOn: String = ",;-\u2010\u00AD",
        val caseless: Boolean = false,
        val headingWords: Set<String> = emptySet(),
        val pageNumberLine: Regex = pageNumberLine("page|sayfa|p\\.|s\\."),
    ) {
        OTHER,
        DEVANAGARI(sentenceEnds = ".!?…:।॥", caseless = true),
        ARABIC(
            sentenceEnds = ".!?…:؟",
            runsOn = ",;-\u2010\u00AD،؛",
            caseless = true,
            headingWords = setOf(
                "الفصل", "الباب", "الجزء", "القسم", "الكتاب", "المقدمة", "مقدمة", "تمهيد", "مدخل", "خاتمة", "الخاتمة", "ملحق",
                "الملحق", "الفهرس", "فهرس", "المحتويات", "إهداء", "الإهداء",
            ),
            pageNumberLine = pageNumberLine("page|p\\.|صفحة|ص\\.?"),
        ),
    }

    private fun scriptOf(language: BookLanguage?): Script {
        val profile = language?.let(LanguageProfile::of)
        return when {
            profile?.devanagari == true -> Script.DEVANAGARI
            profile?.arabicScript == true -> Script.ARABIC
            else -> Script.OTHER
        }
    }

    private val trailingNumber = Regex("^(.*\\p{L}.*?)[\\s|·•—–-]+($D{1,4})$")
    private val leadingNumber = Regex("^($D{1,4})[\\s|·•—–-]+(.*\\p{L}.*)$")

    private val headingWords: Set<String> = setOf(
        "chapter", "part", "book", "prologue", "epilogue", "preface", "introduction", "foreword", "afterword",
        "contents", "appendix", "bölüm", "kısım", "kitap", "önsöz", "sonsöz", "giriş", "içindekiler", "ek", "sunuş",
    )
    private val headingNumberToken = Regex("^(?:$D{1,4}|[ivxlcdm]{1,7})\\.?$", RegexOption.IGNORE_CASE)
    private val closers = "”\"’'»)]}"
    private val paragraphStarters = "“\"‘'«—–-([¿¡"

    /** [cleanPages], then [join]: the whole document as reading blocks. */
    fun clean(pages: List<PdfPageText>, language: BookLanguage? = null): List<RawBlock> = join(cleanPages(pages, language), language)

    /**
     * Normalises lines, removes page furniture and builds each page's paragraphs (not yet joined across pages). In a
     * Hindi book ([language]) a danda ends a sentence and any letter may start a paragraph; an Arabic book is laid out from
     * right to left ([PdfLayoutAnalyzer], [RtlPdfText]). No other book's lines are read differently.
     */
    fun cleanPages(pages: List<PdfPageText>, language: BookLanguage? = null): List<PdfCleanPage> {
        val script = scriptOf(language)
        val layouts = PdfLayoutAnalyzer.analyze(pages.map { it.layout }, rtl = script == Script.ARABIC)
        val lines = pages.mapIndexed { i, page -> layouts[i]?.let(::layoutLines) ?: plainLines(page.text) }
        val kept = stripFurniture(lines, script)
        return pages.mapIndexed { i, page -> paragraphs(page.pageIndex, kept[i], script) }
    }

    /** §3.2.8: no usable text layer (a scan, an image-only or an empty document). */
    fun isScannedOrEmpty(pages: List<PdfCleanPage>): Boolean {
        if (pages.isEmpty()) return true
        val letters = pages.map { it.letterCount }
        if (letters.sum() < MIN_TOTAL_LETTERS) return true
        val textPages = letters.count { it >= MIN_PAGE_LETTERS }
        return textPages * 100 < pages.size * MIN_TEXT_PAGE_PERCENT
    }

    /**
     * The paragraphs of consecutive [pages] as blocks: a paragraph left unfinished at a page end continues into the
     * next page's first one (with the hyphen rule at the seam). Each block's text is [TextCleaner]-clean; empty ones
     * are dropped. Blocks never contain '\n'.
     *
     * v1.6.2 footnote rule: a page's [PdfCleanPage.notes] wait until the paragraph open at their page's end is
     * complete, then follow it as standalone blocks, in page order. A sentence that runs over the page break is
     * therefore never cut by the notes printed under it, and a note is never continued into.
     */
    fun join(pages: List<PdfCleanPage>, language: BookLanguage? = null): List<RawBlock> {
        val script = scriptOf(language)
        val out = ArrayList<PdfParagraph>()
        val notes = ArrayList<PdfParagraph>()
        for (page in pages) {
            page.paragraphs.forEachIndexed { i, p ->
                val prev = out.lastOrNull()
                if (i == 0 && prev != null && continues(prev, p)) {
                    out[out.lastIndex] = merge(prev, p, script)
                } else {
                    out += notes
                    notes.clear()
                    out += p
                }
            }
            notes += page.notes
        }
        out += notes
        return out.mapNotNull { p -> TextCleaner.clean(p.text, language).takeIf { it.isNotEmpty() }?.let { RawBlock(p.kind, it) } }
    }

    // ---- lines ----

    internal fun normalizeLine(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            val lig = ligatures[c]
            if (lig != null) sb.append(lig) else sb.append(c)
        }
        return sb.toString().replace(control, "").replace(spaceRun, " ").trim()
    }

    private fun canonical(line: String): String = line.replace(spaceRun, " ").trim().lowercase(Locale.ROOT)

    // ---- lines ----

    private enum class Kind { BLANK, BODY, HEADING, TABLE_ROW, FOOTNOTE }

    /** One normalised line. [newNote]: a footnote line that opens a note. */
    private class Line(val text: String, val kind: Kind, val newNote: Boolean = false)

    private val blank = Line("", Kind.BLANK)

    private fun plainLines(text: String): List<Line> =
        text.split('\n').map { raw -> normalizeLine(raw).let { if (it.isEmpty()) blank else Line(it, Kind.BODY) } }

    /** The analyzer's lines; a paragraph break becomes an empty line, as PDFBox marks one on the plain path. */
    private fun layoutLines(layout: List<PdfLayoutLine>): List<Line> {
        val out = ArrayList<Line>(layout.size + layout.size / 4)
        for (l in layout) {
            val text = normalizeLine(l.text)
            if (text.isEmpty()) continue
            if (l.role == PdfLineRole.FOOTNOTE) {
                out += Line(text, Kind.FOOTNOTE, newNote = l.breakBefore)
                continue
            }
            if (l.breakBefore && out.isNotEmpty() && out.last().kind != Kind.BLANK) out += blank
            out += Line(
                text,
                when (l.role) {
                    PdfLineRole.HEADING -> Kind.HEADING
                    PdfLineRole.TABLE_ROW -> Kind.TABLE_ROW
                    else -> Kind.BODY
                },
            )
        }
        return out
    }

    // ---- page furniture (§3.2.2–3) ----

    private class Edge(val page: Int, val line: Int, val text: String, val number: Int?, val rest: String?, val bare: Boolean)

    private fun stripFurniture(pages: List<List<Line>>, script: Script): List<List<Line>> {
        val edges = pages.flatMapIndexed { p, lines ->
            val nonBlank = lines.indices.filter { lines[it].text.isNotEmpty() }
            (nonBlank.take(EDGE_LINES) + nonBlank.takeLast(EDGE_LINES)).distinct().map { i -> edge(p, i, lines[i].text, script) }
        }
        // Printed numbering may start after the front matter: an offset (number - pageIndex) shared by two pages is it.
        val offsetPages = HashMap<Int, MutableSet<Int>>()
        for (e in edges) e.number?.let { n -> offsetPages.getOrPut(n - e.page) { HashSet() } += e.page }
        fun isPageNumber(n: Int, page: Int): Boolean = n - page == 1 || (offsetPages[n - page]?.size ?: 0) >= 2

        val remove = HashSet<Pair<Int, Int>>()
        val keyed = ArrayList<Pair<String, Edge>>()
        for (e in edges) {
            if (e.bare) {
                if (e.number != null && isPageNumber(e.number, e.page)) remove += e.page to e.line
                continue
            }
            val key = if (e.number != null && e.rest != null && isPageNumber(e.number, e.page)) canonical(e.rest) else canonical(e.text)
            if (key.any(Char::isLetter)) keyed += key to e
        }
        val pagesByKey = keyed.groupBy({ it.first }, { it.second.page }).mapValues { (_, v) -> v.distinct().sorted() }
        val running = pagesByKey.filterValues { isRunning(it, pages.size) }.keys
        for ((key, e) in keyed) if (key in running) remove += e.page to e.line

        return pages.mapIndexed { p, lines -> lines.filterIndexed { i, _ -> (p to i) !in remove } }
    }

    private fun edge(page: Int, line: Int, text: String, script: Script): Edge {
        script.pageNumberLine.matchEntire(text)?.let { m -> return Edge(page, line, text, numberValue(m.groupValues[1]), null, bare = true) }
        trailingNumber.matchEntire(text)?.let { m -> return Edge(page, line, text, m.groupValues[2].toInt(), m.groupValues[1], bare = false) }
        leadingNumber.matchEntire(text)?.let { m -> return Edge(page, line, text, m.groupValues[1].toInt(), m.groupValues[2], bare = false) }
        return Edge(page, line, text, null, null, bare = false)
    }

    private fun numberValue(token: String): Int? = token.toIntOrNull() ?: RomanNumerals.value(token.uppercase(Locale.ROOT))

    private fun isRunning(pages: List<Int>, pageCount: Int): Boolean {
        if (pages.size < MIN_REPEATS) return false
        if (pages.size * REPEAT_FRACTION_DIVISOR >= pageCount) return true
        var chain = 1
        for (i in 1 until pages.size) {
            chain = if (pages[i] - pages[i - 1] <= CHAIN_GAP) chain + 1 else 1
            if (chain >= MIN_REPEATS) return true
        }
        return false
    }

    // ---- paragraphs (§3.2.4–7) ----

    private fun paragraphs(pageIndex: Int, lines: List<Line>, script: Script): PdfCleanPage {
        val lengths = lines.filter { it.kind == Kind.BODY }.map { it.text.length }.sorted()
        val typical = if (lengths.isEmpty()) 0 else lengths[((lengths.size - 1) * 0.9).toInt()]
        val out = ArrayList<PdfParagraph>()
        val notes = ArrayList<PdfParagraph>()
        var cur: String? = null
        var note: String? = null
        var afterBlank = false
        var last = ""

        fun add(p: PdfParagraph) {
            val prev = out.lastOrNull()
            // A blank line PDFBox put mid-sentence (§3.2.7) is undone like a page seam.
            if (afterBlank && prev != null && continues(prev, p)) out[out.lastIndex] = merge(prev, p, script) else out += p
            afterBlank = false
        }

        fun flush() {
            cur?.let { add(paragraph(it, standalone = false, script)) }
            cur = null
        }

        fun flushNote() {
            note?.let { notes += PdfParagraph(BlockKind.PARAGRAPH, it, open = false, standalone = true, isolated = true) }
            note = null
        }

        for ((i, entry) in lines.withIndex()) {
            val line = entry.text
            when (entry.kind) {
                Kind.BLANK -> {
                    flush()
                    afterBlank = out.isNotEmpty()
                    continue
                }
                Kind.FOOTNOTE -> {
                    if (entry.newNote) flushNote()
                    note = note?.let { joinText(it, line) } ?: line
                    continue
                }
                Kind.HEADING, Kind.TABLE_ROW -> {
                    flush()
                    out += if (entry.kind == Kind.HEADING) {
                        PdfParagraph(BlockKind.HEADING, line, open = false, standalone = true)
                    } else {
                        PdfParagraph(BlockKind.PARAGRAPH, line, open = false, standalone = true, isolated = true)
                    }
                    afterBlank = false
                    last = line
                    continue
                }
                Kind.BODY -> Unit
            }
            val open = cur
            val standalone = isStandalone(line, typical, nextLine(lines, i), script)
            // After a finished sentence, a standalone-shaped line (a verse line, a heading) starts its own paragraph.
            if (open != null && !breaksBefore(last, line, typical, script) && !(standalone && endsSentence(last, script))) {
                cur = joinText(open, line)
            } else {
                flush()
                if (standalone) add(paragraph(line, standalone = true, script)) else cur = line
            }
            last = line
        }
        flush()
        flushNote()
        return PdfCleanPage(pageIndex, out, notes)
    }

    /** The next line that body text could run into (a footnote is never one). */
    private fun nextLine(lines: List<Line>, i: Int): String? =
        (i + 1 until lines.size).firstOrNull { lines[it].kind != Kind.BLANK && lines[it].kind != Kind.FOOTNOTE }?.let { lines[it].text }

    private fun paragraph(text: String, standalone: Boolean, script: Script): PdfParagraph {
        val kind = if (standalone && isHeadingCue(text, script)) BlockKind.HEADING else BlockKind.PARAGRAPH
        return PdfParagraph(kind, text, open = !standalone && !endsSentence(text, script), standalone = standalone)
    }

    /** A soft wrap unless [prev] ends a sentence, is short (a paragraph's last line) and [next] starts like a paragraph. */
    private fun breaksBefore(prev: String, next: String, typical: Int, script: Script): Boolean =
        endsSentence(prev, script) && prev.length < typical * PARAGRAPH_END_RATIO && startsParagraph(next, script)

    private fun isStandalone(line: String, typical: Int, next: String?, script: Script): Boolean {
        // The floor keeps a page of one or two short lines (a title page) from measuring them against themselves.
        val measure = maxOf(typical, TYPICAL_FLOOR)
        if (line.length > STANDALONE_MAX_CHARS || line.length >= measure * STANDALONE_RATIO) return false
        if (endsSentence(line, script) || line.last() in script.runsOn) return false
        if (next != null && next.first().isLowerCase()) return false
        return true
    }

    internal fun isHeadingCue(text: String, script: Script = Script.OTHER): Boolean {
        val words = text.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > HEADING_MAX_WORDS) return false
        // "Chapter 3", "3. Bölüm", "Birinci Bölüm": the cue is the first word, or the second of a short line.
        val candidates = if (words.size > 1 && (headingNumberToken.matches(words[0]) || words.size <= 4)) words.take(2) else words.take(1)
        return candidates.any { w ->
            val bare = w.trimEnd(':', '.', ',')
            if (bare in script.headingWords) return@any true
            // ROOT for "CHAPTER", Turkish for "GİRİŞ"/"BÖLÜM": either reading may be the word.
            bare.lowercase(Locale.ROOT) in headingWords || bare.lowercase(BookLanguage.TR.locale) in headingWords
        }
    }

    private fun endsSentence(text: String, script: Script): Boolean {
        val trimmed = text.trimEnd { it in closers || it == ' ' }
        return trimmed.isNotEmpty() && (trimmed.last() in script.sentenceEnds)
    }

    private fun startsParagraph(line: String, script: Script): Boolean {
        val c = line.first()
        return c.isUpperCase() || c.isTitleCase() || c.isDigit() || c in paragraphStarters || (script.caseless && c.isLetter())
    }

    private fun startsLower(p: PdfParagraph): Boolean = p.text.firstOrNull()?.isLowerCase() == true

    /** §3.2.7: [next] carries on [prev] (a page seam, or a blank line PDFBox put mid-sentence). */
    private fun continues(prev: PdfParagraph, next: PdfParagraph): Boolean {
        if (prev.kind != BlockKind.PARAGRAPH || next.kind != BlockKind.PARAGRAPH || prev.standalone) return false
        if (prev.isolated || next.isolated) return false
        return (prev.open && !next.standalone) || startsLower(next)
    }

    private fun merge(prev: PdfParagraph, next: PdfParagraph, script: Script): PdfParagraph {
        val text = joinText(prev.text, next.text)
        return PdfParagraph(BlockKind.PARAGRAPH, text, open = !endsSentence(text, script), standalone = false)
    }

    /** §3.2.5: one line break between [a] and [b], with de-hyphenation. */
    internal fun joinText(a: String, b: String): String {
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        val last = a.last()
        val letterBefore = a.length >= 2 && a[a.length - 2].isLetter()
        return when {
            last == '\u00AD' -> a.dropLast(1) + b
            (last == '-' || last == '\u2010') && letterBefore -> if (b.first().isLowerCase()) a.dropLast(1) + b else a + b
            last == '—' && letterBefore -> a + b
            else -> "$a $b"
        }
    }
}
