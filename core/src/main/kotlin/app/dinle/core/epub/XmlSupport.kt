package app.dinle.core.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * EPUB files are XML: the XML parser keeps `<title/>` self-closing (the HTML parser would swallow the body
 * into the title) and keeps prefixed names like `dc:title`. Elements are matched by local name, ignoring case,
 * because publishers vary the prefix (or omit it).
 */
internal fun parseXml(text: String): Document = Jsoup.parse(text, "", Parser.xmlParser())

/**
 * v1.6.2: an XHTML content or nav document. Still the XML parser (so `<title/>` and `epub:type` survive), but first
 * [VoidTags.selfClose] closes HTML void elements that an old EPUB 2 left open: under the XML parser an unclosed
 * `<img …>` or `<br>` would otherwise adopt every following paragraph, and the walk drops or skips its subtree.
 */
internal fun parseXhtml(text: String): Document = parseXml(VoidTags.selfClose(text))

internal val Element.localName: String get() = tagName().substringAfter(':')

internal fun Element.isNamed(name: String): Boolean = localName.equals(name, ignoreCase = true)

internal fun Element.descendantsNamed(name: String): List<Element> = getAllElements().filter { it.isNamed(name) }

internal fun Element.childNamed(name: String): Element? = children().firstOrNull { it.isNamed(name) }

private val attributeSeparator = Regex("\\s+")

/** `epub:type` tokens. v1.6.2: split on any whitespace run (tabs and newlines occur), not only on one space. */
internal fun Element.epubTypes(): Set<String> = tokens(attr("epub:type"))

/** v1.6.2: DPUB-ARIA `role` tokens ("doc-footnote", "doc-pagebreak", …), lowercased. */
internal fun Element.ariaRoles(): Set<String> = tokens(attr("role")).mapTo(LinkedHashSet()) { it.lowercase() }

/** Whitespace-separated attribute tokens (`epub:type`, `role`, the OPF's `properties`). */
internal fun tokens(value: String): Set<String> =
    value.split(attributeSeparator).filterTo(LinkedHashSet()) { it.isNotEmpty() }

/**
 * v1.6.2: the table-of-contents `<nav>` of a nav document: the one typed `epub:type="toc"` or `role="doc-toc"`, else
 * the first untyped `<nav>` (no `epub:type`, no `role`) holding an `<ol>`. A typed nav of another kind (landmarks,
 * page-list) is never taken for the contents.
 */
internal fun Document.tocNav(): Element? {
    val navs = descendantsNamed("nav")
    return navs.firstOrNull { "toc" in it.epubTypes() || "doc-toc" in it.ariaRoles() }
        ?: navs.firstOrNull { it.epubTypes().isEmpty() && it.ariaRoles().isEmpty() && it.descendantsNamed("ol").isNotEmpty() }
}

/**
 * Self-closes HTML void elements (`<img …>` → `<img …/>`) left open in XHTML. Deterministic and linear: comments,
 * CDATA sections, processing instructions, declarations and the raw text of `<script>`/`<style>` are copied untouched;
 * a void tag already closed (`<br/>`) or followed directly by its own end tag (`<img …></img>`) is left as it is.
 */
internal object VoidTags {
    private val void: Set<String> = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
    )
    private val rawText: Set<String> = setOf("script", "style")

    fun selfClose(text: String): String {
        if ('<' !in text) return text
        var out: StringBuilder? = null
        var copied = 0 // text[copied, i) is not yet in out
        var i = 0
        val n = text.length
        while (i < n) {
            if (text[i] != '<') {
                i++
                continue
            }
            when {
                text.startsWith("<!--", i) -> i = skipPast(text, i + 4, "-->")
                text.startsWith("<![CDATA[", i) -> i = skipPast(text, i + 9, "]]>")
                text.startsWith("<?", i) -> i = skipPast(text, i + 2, "?>")
                text.startsWith("<!", i) || text.startsWith("</", i) -> i = skipPast(text, i + 2, ">")
                i + 1 < n && text[i + 1].isLetter() -> {
                    val nameEnd = nameEnd(text, i + 1)
                    val name = text.substring(i + 1, nameEnd)
                    val close = tagEnd(text, nameEnd)
                    if (close < 0) {
                        // Not a well-formed start tag (unterminated, or another '<' first): leave it to jsoup.
                        i = nameEnd
                        continue
                    }
                    val local = name.substringAfter(':').lowercase()
                    val selfClosed = text[close - 1] == '/'
                    when {
                        local in void && !selfClosed && !endTagFollows(text, close + 1, name) -> {
                            val sb = out ?: StringBuilder(n + 64).also { out = it }
                            sb.append(text, copied, close).append('/')
                            copied = close
                            i = close + 1
                        }
                        local in rawText && !selfClosed -> i = rawTextEnd(text, close + 1, local)
                        else -> i = close + 1
                    }
                }
                else -> i++
            }
        }
        return out?.append(text, copied, n)?.toString() ?: text
    }

    /** Index just past [end] searched from [from], or the end of [text] when it never comes. */
    private fun skipPast(text: String, from: Int, end: String): Int {
        val at = text.indexOf(end, from)
        return if (at < 0) text.length else at + end.length
    }

    private fun nameEnd(text: String, from: Int): Int {
        var j = from
        while (j < text.length && (text[j].isLetterOrDigit() || text[j] == ':' || text[j] == '-' || text[j] == '_' || text[j] == '.')) j++
        return j
    }

    /** Index of the `>` closing a start tag, skipping quoted attribute values; -1 when there is none. */
    private fun tagEnd(text: String, from: Int): Int {
        var j = from
        var quote = 0.toChar()
        while (j < text.length) {
            val c = text[j]
            if (quote != 0.toChar()) {
                if (c == quote) quote = 0.toChar()
            } else if (c == '"' || c == '\'') {
                quote = c
            } else if (c == '>') {
                return j
            } else if (c == '<') {
                return -1 // a new tag before this one closed: not a well-formed start tag
            }
            j++
        }
        return -1
    }

    /** True when only whitespace stands between [from] and `</name>`. */
    private fun endTagFollows(text: String, from: Int, name: String): Boolean {
        var j = from
        while (j < text.length && text[j].isWhitespace()) j++
        if (!text.startsWith("</", j)) return false
        val end = nameEnd(text, j + 2)
        return text.substring(j + 2, end).equals(name, ignoreCase = true)
    }

    /** Index just past `</script>` / `</style>` (any case), or the end of [text]. */
    private fun rawTextEnd(text: String, from: Int, name: String): Int {
        val at = text.indexOf("</$name", from, ignoreCase = true)
        return if (at < 0) text.length else skipPast(text, at + 2, ">")
    }
}
