package app.dinle.core.epub

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.TextCleaner

/**
 * Chapter titles keyed by spine href (zip path, #fragment ignored). The first TOC entry for a file wins, so a
 * nested sub-section entry (`ch2.xhtml#alt`) never renames its chapter. EPUB3 nav first, else EPUB2 NCX.
 */
object TocParser {
    fun parse(archive: EpubArchive, opf: OpfPackage): Map<String, String> {
        val fromNav = opf.navHref?.let { href -> archive.readText(href)?.let { navTitles(href, it, opf.language) } }.orEmpty()
        if (fromNav.isNotEmpty()) return fromNav
        return opf.ncxHref?.let { href -> archive.readText(href)?.let { ncxTitles(href, it, opf.language) } }.orEmpty()
    }

    /** v1.6.2: the TOC nav is found as [tocNav] finds it (`epub:type="toc"`, `role="doc-toc"`, else an untyped one). */
    private fun navTitles(navHref: String, text: String, language: BookLanguage?): Map<String, String> {
        val titles = linkedMapOf<String, String>()
        val tocNav = parseXhtml(text).tocNav() ?: return titles
        for (a in tocNav.descendantsNamed("a")) {
            val href = a.attr("href").takeIf { it.isNotBlank() } ?: continue
            val title = TextCleaner.clean(a.text(), language)
            if (title.isNotEmpty()) titles.putIfAbsent(EpubArchive.resolve(navHref, href), title)
        }
        return titles
    }

    private fun ncxTitles(ncxHref: String, text: String, language: BookLanguage?): Map<String, String> {
        val titles = linkedMapOf<String, String>()
        // getAllElements() is document order, so parents come before their nested navPoints.
        for (point in parseXml(text).descendantsNamed("navPoint")) {
            val src = point.childNamed("content")?.attr("src")?.takeIf { it.isNotBlank() } ?: continue
            val label = point.childNamed("navLabel")?.childNamed("text")?.text() ?: continue
            val title = TextCleaner.clean(label, language)
            if (title.isNotEmpty()) titles.putIfAbsent(EpubArchive.resolve(ncxHref, src), title)
        }
        return titles
    }
}
