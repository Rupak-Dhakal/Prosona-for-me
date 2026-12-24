package app.dinle.core.epub

import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.TextCleaner
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** One cleaned, non-empty block of display text. v1.5.3: a `<br>` inside it is a '\n' (see [LineBreaks]). */
data class RawBlock(
    val kind: BlockKind,
    val text: String,
    /** Its part in a play with semantic markup ([DramaMarkup]); it never changes [text]. Null for everything else. */
    val drama: BlockDrama? = null,
)

/**
 * XHTML → display blocks (§3.2). Only text survives: no CSS or images. v1.6.2 (TEXT_PIPELINE_VERSION 2): unclosed
 * EPUB 2 void tags are recovered ([parseXhtml]), page-break markers, note references and footnote/endnote bodies are
 * skipped (EPUB 3 `epub:type` and DPUB-ARIA `role`), a table row of plain cells reads as one block, and captions are
 * blocks of their own.
 */
object XhtmlBlockExtractor {
    private val blockKinds: Map<String, BlockKind> = mapOf(
        "h1" to BlockKind.HEADING, "h2" to BlockKind.HEADING, "h3" to BlockKind.HEADING,
        "h4" to BlockKind.HEADING, "h5" to BlockKind.HEADING, "h6" to BlockKind.HEADING,
        "p" to BlockKind.PARAGRAPH, "blockquote" to BlockKind.QUOTE, "li" to BlockKind.LIST_ITEM,
        "dt" to BlockKind.LIST_ITEM, "dd" to BlockKind.LIST_ITEM, "pre" to BlockKind.PREFORMATTED,
        // v1.6.2: a caption is a paragraph of its own, never glued to the figure's or table's text around it.
        "figcaption" to BlockKind.PARAGRAPH, "caption" to BlockKind.PARAGRAPH,
    )

    private val inline: Set<String> = setOf(
        "a", "abbr", "b", "bdi", "bdo", "big", "cite", "code", "del", "dfn", "em", "font", "i", "ins", "kbd",
        "label", "mark", "q", "rb", "rp", "rt", "ruby", "s", "samp", "small", "span", "strike", "strong", "sub",
        "sup", "time", "tt", "u", "var", "wbr", "br",
    )

    private val dropped: Set<String> = setOf(
        "script", "style", "nav", "head", "title", "img", "image", "svg", "video", "audio", "object", "iframe",
        "noscript", "math", "canvas", "embed", "picture", "source", "map",
    )

    private val footnoteTypes = setOf("footnote", "endnote", "rearnote")
    private val footnoteRoles = setOf("doc-footnote", "doc-endnote", "doc-rearnote")

    /** Containers that may hold a whole note; an untyped `section`/`div` (a chapter) is never one of these by name. */
    private val noteContainers = setOf("aside", "section", "div", "p", "li")

    private val tableCells = setOf("td", "th")
    private const val CELL_SEPARATOR = " · "

    /** [language] is the book's; it only decides which invisible characters stay (`TextCleaner.clean`). */
    fun extract(xhtml: String, language: BookLanguage? = null): List<RawBlock> = walkDocument(xhtml, language, sink = null)

    /**
     * The same walk as [extract] (so `blocks` is byte-identical to it), also recording where each element `id`
     * (and each `<a name>`) lands: the block holding the element's first emitted text, else the next block
     * emitted after it. Elements inside dropped subtrees (script, nav, footnote asides, noterefs…) are not
     * recorded, and neither is an id with no block after it.
     */
    fun extractWithAnchors(xhtml: String, language: BookLanguage? = null): AnchoredBlocks {
        val sink = AnchorSink()
        return AnchoredBlocks(walkDocument(xhtml, language, sink), sink.anchors)
    }

    private fun walkDocument(xhtml: String, language: BookLanguage?, sink: AnchorSink?): List<RawBlock> {
        val doc = parseXhtml(xhtml)
        val body = doc.descendantsNamed("body").firstOrNull() ?: doc
        val out = mutableListOf<RawBlock>()
        walk(body, BlockKind.PARAGRAPH, language, out, sink)
        return out
    }

    /**
     * Text sitting directly in a container becomes its own block; nested block elements recurse.
     * [sink] only observes: it never changes what is emitted, which is what keeps [extract] stable.
     */
    private fun walk(container: Element, kind: BlockKind, language: BookLanguage?, out: MutableList<RawBlock>, sink: AnchorSink?) {
        sink?.enter(container)
        val buffer = InlineBuffer(language)
        fun flush() {
            val text = buffer.cleaned()
            if (text.isNotEmpty()) {
                val directions = buffer.directions()
                out += RawBlock(kind, text, if (directions.isEmpty()) null else BlockDrama(directions = directions))
                sink?.emitted(out.size - 1)
            }
            buffer.clear()
        }
        for (node in container.childNodes()) {
            when (node) {
                is TextNode -> buffer.append(node.wholeText)
                is Element -> when {
                    isSkipped(node, buffer.raw) -> Unit
                    isInline(node) -> appendInline(node, buffer, sink)
                    else -> {
                        // Flushing first also keeps a block element's id off the text that precedes it. An <hr> (a
                        // scene break) has no text of its own: it only ends the text before it.
                        flush()
                        val first = out.size
                        if (isPlainRow(node)) emitRow(node, kind, language, out, sink) else walk(node, childKind(node.name(), kind), language, out, sink)
                        markDrama(node, first, out)
                    }
                }
            }
        }
        flush()
    }

    /** Notes on the blocks [el] gave (from [first] on) what its own drama markup says of them; their text stays. */
    private fun markDrama(el: Element, first: Int, out: MutableList<RawBlock>) {
        if (first == out.size) return
        val mark: (RawBlock, BlockDrama) -> BlockDrama = when {
            DramaTypes.isDirection(el) -> { block, drama -> drama.copy(directions = listOf(block.text.indices)) }
            DramaTypes.isSpeakerCell(el) -> { block, drama ->
                drama.copy(cue = DramaTypes.speakerCell(block.text, drama.directions), speechStart = block.text.length)
            }
            DramaTypes.isPlayTable(el) -> { _, drama -> drama.copy(inPlayTable = true) }
            else -> return
        }
        for (i in first until out.size) out[i] = out[i].let { it.copy(drama = mark(it, it.drama ?: BlockDrama())) }
    }

    private fun appendInline(el: Element, buffer: InlineBuffer, sink: AnchorSink?) {
        if (DramaTypes.isDirection(el)) buffer.direction { appendInlineContent(el, buffer, sink) } else appendInlineContent(el, buffer, sink)
    }

    private fun appendInlineContent(el: Element, buffer: InlineBuffer, sink: AnchorSink?) {
        sink?.enter(el)
        if (el.name() == "br") {
            buffer.lineBreak()
            return
        }
        for (node in el.childNodes()) {
            when (node) {
                is TextNode -> buffer.append(node.wholeText)
                is Element -> if (!isSkipped(node, buffer.raw)) appendInline(node, buffer, sink)
            }
        }
    }

    /**
     * v1.6.2: a `<tr>` whose cells hold only inline content reads as one block, cells joined by [CELL_SEPARATOR], so
     * `<td>Alpha</td><td>Beta</td>` is "Alpha · Beta" (one pause per cell, never "AlphaBeta"). Empty cells are left
     * out. A row with block content in a cell is walked like any container instead (each block on its own).
     */
    private fun emitRow(tr: Element, kind: BlockKind, language: BookLanguage?, out: MutableList<RawBlock>, sink: AnchorSink?) {
        sink?.enter(tr)
        val row = StringBuilder()
        var drama: BlockDrama? = null
        for (cell in tr.children()) {
            if (isSkipped(cell, "")) continue
            sink?.enter(cell)
            val buffer = InlineBuffer(language)
            for (node in cell.childNodes()) {
                when (node) {
                    is TextNode -> buffer.append(node.wholeText)
                    is Element -> if (!isSkipped(node, buffer.raw)) appendInline(node, buffer, sink)
                }
            }
            val text = buffer.cleaned()
            if (text.isEmpty()) continue
            if (row.isNotEmpty()) row.append(CELL_SEPARATOR)
            val at = row.length
            row.append(text)
            val directions = if (DramaTypes.isDirection(cell)) listOf(text.indices) else buffer.directions()
            val cue = if (DramaTypes.isSpeakerCell(cell)) DramaTypes.speakerCell(text, directions) else null
            if (cue == null && directions.isEmpty()) continue
            val known = drama ?: BlockDrama()
            drama = known.copy(
                cue = known.cue ?: cue?.copy(range = cue.range.shifted(at)),
                directions = known.directions + directions.map { it.shifted(at) },
                speechStart = if (known.cue == null && cue != null) at + text.length + CELL_SEPARATOR.length else known.speechStart,
            )
        }
        if (row.isEmpty()) return
        out += RawBlock(kind, row.toString(), drama)
        sink?.emitted(out.size - 1)
    }

    private fun IntRange.shifted(by: Int): IntRange = first + by..last + by

    /** A `<tr>` of `<td>`/`<th>` cells with inline content only (no paragraphs, lists or nested tables in a cell). */
    private fun isPlainRow(el: Element): Boolean {
        if (el.name() != "tr") return false
        if (el.childNodes().any { it is TextNode && !it.isBlank }) return false
        return el.children().all { cell ->
            isSkipped(cell, "") ||
                (cell.name() in tableCells && cell.getAllElements().drop(1).all { it.name() in inline || it.name() in dropped })
        }
    }

    /** A <p> inside <blockquote>/<li> keeps the outer kind; containers (div, section, ul…) inherit. */
    private fun childKind(name: String, parent: BlockKind): BlockKind {
        val own = blockKinds[name] ?: return parent
        return if (own == BlockKind.PARAGRAPH && (parent == BlockKind.QUOTE || parent == BlockKind.LIST_ITEM)) parent else own
    }

    private fun isInline(el: Element): Boolean =
        el.name() in inline && el.getAllElements().drop(1).all { it.name() in inline || it.name() in dropped }

    /**
     * Whether [el] and its subtree are left out of the text. [before] is the raw inline text already gathered for the
     * current block: only the `<sup>` rule looks at it ([FootnoteMarkers]).
     *
     * v1.6.2 adds, besides the dropped elements and EPUB 2/3 note references of v1.0:
     *  - page-break markers: `epub:type="pagebreak"` or `role="doc-pagebreak"`, on any element;
     *  - note references and back links: `epub:type` noteref/backlink, `role` doc-noteref/doc-backlink;
     *  - note bodies: an aside, section, div, p or li typed footnote/endnote/rearnote (`epub:type`) or
     *    doc-footnote/doc-endnote/doc-rearnote (`role`). An untyped section or div is never skipped.
     */
    private fun isSkipped(el: Element, before: CharSequence): Boolean {
        val name = el.name()
        if (name in dropped) return true
        val types = el.epubTypes()
        val roles = el.ariaRoles()
        if ("pagebreak" in types || "doc-pagebreak" in roles) return true
        if ("noteref" in types || "backlink" in types || "doc-noteref" in roles || "doc-backlink" in roles) return true
        if (name in noteContainers && (types.any { it in footnoteTypes } || roles.any { it in footnoteRoles })) return true
        return name == "sup" && FootnoteMarkers.isNoteMarker(el, before)
    }

    private fun Element.name(): String = localName.lowercase()

    /**
     * One block's inline text as it is walked, with where its `<br>` elements fell. Each `<br>` is still written as
     * the one space it was up to v1.5.2, so [cleaned] can keep every offset ([LineBreaks]).
     */
    private class InlineBuffer(private val language: BookLanguage?) {
        private val text = StringBuilder()
        private val breaks = ArrayList<Int>()
        private val rawDirections = ArrayList<IntRange>()

        /** The text so far, uncleaned: what a `<sup>` directly follows. */
        val raw: CharSequence get() = text

        fun append(s: String) {
            text.append(s)
        }

        fun lineBreak() {
            breaks += text.length
            text.append(' ')
        }

        /** What [content] appends is a stage direction. */
        inline fun direction(content: () -> Unit) {
            val from = text.length
            content()
            if (text.length > from) rawDirections += from until text.length
        }

        fun cleaned(): String = LineBreaks.clean(text.toString(), breaks, language)

        /**
         * The stage directions as ranges of [cleaned]. Cleaning is local, so a raw prefix cleans to a prefix of the
         * block, less the space it may end on.
         */
        fun directions(): List<IntRange> {
            if (rawDirections.isEmpty()) return emptyList()
            val whole = cleaned()
            return rawDirections.mapNotNull { raw ->
                var start = TextCleaner.clean(text.substring(0, raw.first), language).length
                val end = TextCleaner.clean(text.substring(0, raw.last + 1), language).length.coerceAtMost(whole.length)
                while (start < end && whole[start].isWhitespace()) start++
                if (start < end) start until end else null
            }
        }

        fun clear() {
            text.setLength(0)
            breaks.clear()
            rawDirections.clear()
        }
    }

    /**
     * Ids wait in [pending] until the walk emits its next block: an element entered before (or while) a block's
     * buffer fills belongs to the block that flush produces. The first occurrence of an id wins.
     */
    private class AnchorSink {
        val anchors: LinkedHashMap<String, Int> = LinkedHashMap()
        private val pending = ArrayList<String>()

        fun enter(el: Element) {
            el.attr("id").trim().takeIf { it.isNotEmpty() }?.let { pending += it }
            if (el.name() == "a") el.attr("name").trim().takeIf { it.isNotEmpty() }?.let { pending += it }
        }

        fun emitted(blockIndex: Int) {
            for (id in pending) anchors.putIfAbsent(id, blockIndex)
            pending.clear()
        }
    }
}

/**
 * [blocks] exactly as [XhtmlBlockExtractor.extract] returns them; [anchors] maps an element id (or `<a name>`)
 * to the index of its block in [blocks].
 */
data class AnchoredBlocks(val blocks: List<RawBlock>, val anchors: Map<String, Int>) {
    /**
     * Each anchor's char offset in the assembled chapter text: its block's start, with blocks joined by one
     * '\n' exactly as in [BookIndexer.assemble].
     */
    fun charOffsets(): Map<String, Int> {
        val starts = IntArray(blocks.size)
        var start = 0
        blocks.forEachIndexed { i, block ->
            starts[i] = start
            start += block.text.length + 1
        }
        return anchors.mapValues { (_, blockIndex) -> starts[blockIndex] }
    }
}
