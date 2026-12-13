package app.dinle.core.epub

import app.dinle.core.model.BlockKind
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

/** One cleaned, non-empty block of display text. v1.5.3: a `<br>` inside it is a '\n' (see [LineBreaks]). */
data class RawBlock(val kind: BlockKind, val text: String)

/** XHTML → display blocks (§3.2). Only text survives: no CSS, images or tables layout (Phase 2 non-goals). */
object XhtmlBlockExtractor {
    private val blockKinds: Map<String, BlockKind> = mapOf(
        "h1" to BlockKind.HEADING, "h2" to BlockKind.HEADING, "h3" to BlockKind.HEADING,
        "h4" to BlockKind.HEADING, "h5" to BlockKind.HEADING, "h6" to BlockKind.HEADING,
        "p" to BlockKind.PARAGRAPH, "blockquote" to BlockKind.QUOTE, "li" to BlockKind.LIST_ITEM,
        "dt" to BlockKind.LIST_ITEM, "dd" to BlockKind.LIST_ITEM, "pre" to BlockKind.PREFORMATTED,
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
    private val noteMarker = Regex("[\\d*\\s]+")

    fun extract(xhtml: String): List<RawBlock> = walkDocument(xhtml, sink = null)

    /**
     * The same walk as [extract] (so `blocks` is byte-identical to it), also recording where each element `id`
     * (and each `<a name>`) lands: the block holding the element's first emitted text, else the next block
     * emitted after it. Elements inside dropped subtrees (script, nav, footnote asides, noterefs…) are not
     * recorded, and neither is an id with no block after it.
     */
    fun extractWithAnchors(xhtml: String): AnchoredBlocks {
        val sink = AnchorSink()
        return AnchoredBlocks(walkDocument(xhtml, sink), sink.anchors)
    }

    private fun walkDocument(xhtml: String, sink: AnchorSink?): List<RawBlock> {
        val doc = parseXml(xhtml)
        val body = doc.descendantsNamed("body").firstOrNull() ?: doc
        val out = mutableListOf<RawBlock>()
        walk(body, BlockKind.PARAGRAPH, out, sink)
        return out
    }

    /**
     * Text sitting directly in a container becomes its own block; nested block elements recurse.
     * [sink] only observes: it never changes what is emitted, which is what keeps [extract] stable.
     */
    private fun walk(container: Element, kind: BlockKind, out: MutableList<RawBlock>, sink: AnchorSink?) {
        sink?.enter(container)
        val buffer = InlineBuffer()
        fun flush() {
            val text = buffer.cleaned()
            if (text.isNotEmpty()) {
                out += RawBlock(kind, text)
                sink?.emitted(out.size - 1)
            }
            buffer.clear()
        }
        for (node in container.childNodes()) {
            when (node) {
                is TextNode -> buffer.append(node.wholeText)
                is Element -> when {
                    isSkipped(node) -> Unit
                    isInline(node) -> appendInline(node, buffer, sink)
                    else -> {
                        // Flushing first also keeps a block element's id off the text that precedes it.
                        flush()
                        walk(node, childKind(node.name(), kind), out, sink)
                    }
                }
            }
        }
        flush()
    }

    private fun appendInline(el: Element, buffer: InlineBuffer, sink: AnchorSink?) {
        sink?.enter(el)
        if (el.name() == "br") {
            buffer.lineBreak()
            return
        }
        for (node in el.childNodes()) {
            when (node) {
                is TextNode -> buffer.append(node.wholeText)
                is Element -> if (!isSkipped(node)) appendInline(node, buffer, sink)
            }
        }
    }

    /** A <p> inside <blockquote>/<li> keeps the outer kind; containers (div, section, ul…) inherit. */
    private fun childKind(name: String, parent: BlockKind): BlockKind {
        val own = blockKinds[name] ?: return parent
        return if (own == BlockKind.PARAGRAPH && (parent == BlockKind.QUOTE || parent == BlockKind.LIST_ITEM)) parent else own
    }

    private fun isInline(el: Element): Boolean =
        el.name() in inline && el.getAllElements().drop(1).all { it.name() in inline || it.name() in dropped }

    private fun isSkipped(el: Element): Boolean {
        val name = el.name()
        return name in dropped ||
            (name == "aside" && el.epubTypes().any { it in footnoteTypes }) ||
            (name == "a" && "noteref" in el.epubTypes()) ||
            (name == "sup" && el.text().matches(noteMarker))
    }

    private fun Element.name(): String = localName.lowercase()

    /**
     * One block's inline text as it is walked, with where its `<br>` elements fell. Each `<br>` is still written as
     * the one space it was up to v1.5.2, so [cleaned] can keep every offset ([LineBreaks]).
     */
    private class InlineBuffer {
        private val text = StringBuilder()
        private val breaks = ArrayList<Int>()

        fun append(s: String) {
            text.append(s)
        }

        fun lineBreak() {
            breaks += text.length
            text.append(' ')
        }

        fun cleaned(): String = LineBreaks.clean(text.toString(), breaks)

        fun clear() {
            text.setLength(0)
            breaks.clear()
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
