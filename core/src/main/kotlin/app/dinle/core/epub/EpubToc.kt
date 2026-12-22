package app.dinle.core.epub

import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.text.TextCleaner
import org.jsoup.nodes.Element
import java.io.ByteArrayOutputStream
import java.util.IdentityHashMap

/**
 * One entry of the book's own table of contents (§14.1), mapped onto reading positions.
 *
 * @property title the entry's label, cleaned with [TextCleaner.clean]; never empty.
 * @property chapterIndex the spine index ([Chapter.index]) of the linear chapter the entry points into.
 * @property fragmentId the percent-decoded `#fragment` of the entry's href, or null when it has none.
 * @property charOffset where the fragment's block starts in `ChapterText.text`; 0 without a fragment or when the
 *   fragment is not found.
 * @property children nested entries, in TOC order.
 */
data class TocNode(
    val title: String,
    val chapterIndex: Int,
    val fragmentId: String?,
    val charOffset: Int,
    val children: List<TocNode>,
)

/**
 * Parses the EPUB's own TOC into a [TocNode] tree: the EPUB 3 nav (`<nav epub:type="toc">`, `<nav role="doc-toc">`,
 * else an untyped `<nav>` with an `<ol>`) first, else the EPUB 2 NCX. Offsets are left at 0 here; [BookIndexer.toc] fills them in from the chapters' anchors.
 *
 * An entry that maps to no linear chapter (dead or non-linear href, an un-linked `<span>` heading) or has an
 * empty title gets no node; its children move up to its level. Nesting stops at [MAX_DEPTH]: deeper entries
 * become (childless) children of the depth-[MAX_DEPTH] node, in document order.
 */
object EpubToc {
    /** Roots are depth 1. A depth-8 node's children are leaves holding every deeper entry. */
    const val MAX_DEPTH: Int = 8

    /** Never throws: a malformed or missing TOC yields an empty list. */
    fun parse(archive: EpubArchive, opf: OpfPackage, chapters: List<Chapter>): List<TocNode> {
        val fromNav = safely { opf.navHref?.let { path -> archive.readText(path)?.let { navTree(path, it, chapters, opf.language) } } }
        if (fromNav.isNotEmpty()) return fromNav
        return safely { opf.ncxHref?.let { path -> archive.readText(path)?.let { ncxTree(path, it, chapters, opf.language) } } }
    }

    /** v1.6.2: the nav is located by [tocNav]: `epub:type="toc"`, `role="doc-toc"`, else the first untyped `<nav><ol>`. */
    internal fun navTree(navPath: String, text: String, chapters: List<Chapter>, language: BookLanguage? = null): List<TocNode> {
        val root = parseXhtml(text).tocNav() ?: return emptyList()
        return buildTree(root, root.descendantsNamed("li"), { it.isNamed("li") }, chapters) { li ->
            val a = ownLink(li) ?: return@buildTree null
            Entry(TextCleaner.clean(a.text(), language), navPath, a.attr("href"))
        }
    }

    internal fun ncxTree(ncxPath: String, text: String, chapters: List<Chapter>, language: BookLanguage? = null): List<TocNode> {
        val root = parseXml(text).descendantsNamed("navMap").firstOrNull() ?: return emptyList()
        return buildTree(root, root.descendantsNamed("navPoint"), { it.isNamed("navPoint") }, chapters) { point ->
            val label = point.childNamed("navLabel")?.childNamed("text")?.text() ?: return@buildTree null
            val src = point.childNamed("content")?.attr("src") ?: return@buildTree null
            Entry(TextCleaner.clean(label, language), ncxPath, src)
        }
    }

    /** Chapter index → the fragments some node points into there: the only chapters whose anchors are read. */
    internal fun fragmentTargets(tree: List<TocNode>): Map<Int, Set<String>> {
        val out = LinkedHashMap<Int, MutableSet<String>>()
        fun visit(nodes: List<TocNode>) {
            for (n in nodes) {
                n.fragmentId?.let { out.getOrPut(n.chapterIndex) { LinkedHashSet() } += it }
                visit(n.children)
            }
        }
        visit(tree)
        return out
    }

    /** Copies [tree] with each fragment's offset from [offsetOf]; null (not found) and no fragment give 0. */
    internal fun withOffsets(tree: List<TocNode>, offsetOf: (chapterIndex: Int, fragmentId: String) -> Int?): List<TocNode> =
        tree.map { n ->
            n.copy(
                charOffset = n.fragmentId?.let { offsetOf(n.chapterIndex, it) } ?: 0,
                children = withOffsets(n.children, offsetOf),
            )
        }

    /** A raw TOC entry before mapping: its label and its href as written in the file at [basePath]. */
    private class Entry(val title: String, val basePath: String, val href: String)

    private class Builder(val title: String, val chapterIndex: Int, val fragmentId: String?, val depth: Int) {
        val children: MutableList<Builder> = ArrayList()

        /** Where this node's TOC children go: itself, or past the depth cap, the depth-[MAX_DEPTH] ancestor. */
        lateinit var attachPoint: Builder

        fun build(): TocNode = TocNode(title, chapterIndex, fragmentId, 0, children.map { it.build() })
    }

    /**
     * Iterative over [entries] (document order, so a parent precedes its children): each entry hangs under its
     * nearest *mapped* entry ancestor, which is how dropped entries lift their children. No recursion follows the
     * file's nesting, so a runaway TOC cannot overflow the stack; [Builder.build] recurses at most MAX_DEPTH + 1.
     */
    private fun buildTree(
        root: Element,
        entries: List<Element>,
        isEntry: (Element) -> Boolean,
        chapters: List<Chapter>,
        read: (Element) -> Entry?,
    ): List<TocNode> {
        val roots = ArrayList<Builder>()
        // For each entry element: the builder its children attach under (its own node, or the one it inherited).
        val owner = IdentityHashMap<Element, Builder?>()
        for (el in entries) {
            val parent: Builder? = nearestEntryAncestor(el, root, isEntry)?.let { owner[it] }
            val target = read(el)?.let { resolve(it, chapters) }
            if (target == null) {
                owner[el] = parent
                continue
            }
            val attach = parent?.attachPoint
            val depth = (attach?.depth ?: 0) + 1
            val node = Builder(target.title, target.chapterIndex, target.fragmentId, depth)
            node.attachPoint = if (depth <= MAX_DEPTH || attach == null) node else attach
            if (attach == null) roots += node else attach.children += node
            owner[el] = node
        }
        return roots.map { it.build() }
    }

    private class Target(val title: String, val chapterIndex: Int, val fragmentId: String?)

    private fun resolve(entry: Entry, chapters: List<Chapter>): Target? {
        if (entry.title.isEmpty()) return null
        val href = entry.href.trim()
        if (href.isEmpty()) return null
        val pathPart = href.substringBefore('#')
        // "#id" alone points into the TOC file itself (it can be in the spine).
        val path = if (pathPart.substringBefore('?').isEmpty()) entry.basePath else EpubArchive.resolve(entry.basePath, pathPart)
        val chapter = chapters.firstOrNull { it.href == path }
            ?: chapters.firstOrNull { it.href.equals(path, ignoreCase = true) }
            ?: return null
        val fragment = percentDecode(href.substringAfter('#', "")).takeIf { it.isNotEmpty() }
        return Target(entry.title, chapter.index, fragment)
    }

    private fun nearestEntryAncestor(el: Element, root: Element, isEntry: (Element) -> Boolean): Element? {
        var p = el.parent()
        while (p != null && p !== root) {
            if (isEntry(p)) return p
            p = p.parent()
        }
        return null
    }

    /** The `<a>` labelling [li] itself, not one inside its nested list. A `<span>`-only heading has none. */
    private fun ownLink(li: Element): Element? =
        li.children().asSequence()
            .filterNot { it.isNamed("ol") || it.isNamed("ul") }
            .firstNotNullOfOrNull { child -> if (child.isNamed("a")) child else child.descendantsNamed("a").firstOrNull() }
            ?.takeIf { it.attr("href").isNotBlank() }

    private inline fun safely(block: () -> List<TocNode>?): List<TocNode> =
        try {
            block().orEmpty()
        } catch (e: Exception) {
            emptyList()
        }

    /** UTF-8 percent-decoding as in [EpubArchive.resolve]: '+' stays a literal plus, a bad escape stays as is. */
    private fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val hex = if (c == '%' && i + 2 < s.length && isHex(s[i + 1]) && isHex(s[i + 2])) {
                s.substring(i + 1, i + 3).toInt(16)
            } else {
                null
            }
            if (hex != null) {
                out.write(hex)
                i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    private fun isHex(c: Char): Boolean = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
}
