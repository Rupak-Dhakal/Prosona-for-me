package app.dinle.core.epub

import app.dinle.core.epub.TocFixtures.Doc
import app.dinle.core.model.BlockKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** v1.6.2 (TEXT_PIPELINE_VERSION 2): EPUB 2/3 XHTML recovery, ARIA and footnote filtering, tables, captions, TOC. */
class XhtmlExtractionV2Test {
    @get:Rule
    val tmp = TemporaryFolder()

    /** Every fixture also proves the anchor walk emits byte-identical blocks. */
    private fun blocks(xhtml: String): List<RawBlock> {
        val plain = XhtmlBlockExtractor.extract(xhtml)
        assertEquals(plain, XhtmlBlockExtractor.extractWithAnchors(xhtml).blocks)
        return plain
    }

    private fun texts(body: String): List<String> = blocks(EpubFixtures.xhtml("t", body)).map { it.text }

    // --- malformed EPUB 2 markup ---------------------------------------------------------------------------------

    private val oldEpub2 = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.1//EN" "http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd">
<html xmlns="http://www.w3.org/1999/xhtml">
<head><title>Old</title><meta http-equiv="Content-Type" content="text/html; charset=utf-8">
<link rel="stylesheet" href="s.css" type="text/css"></head>
<body>
<p><img src="x.jpg" alt="a > b">First paragraph after an image.</p>
<p>Line one<br>line two.</p>
<hr>
<p>After the rule.</p>
<p>A <span>word<wbr>break</span> here.</p>
<p>Last paragraph.</p>
</body></html>"""

    @Test
    fun `unclosed EPUB 2 void tags lose no paragraph`() {
        assertEquals(
            listOf("First paragraph after an image.", "Line one\nline two.", "After the rule.", "A wordbreak here.", "Last paragraph."),
            blocks(oldEpub2).map { it.text },
        )
    }

    @Test
    fun `the void tag pass leaves comments, CDATA, scripts and closed tags alone`() {
        val untouched = listOf(
            "<!-- <img src=\"a\"> --><p>x</p>",
            "<p><![CDATA[ <br> ]]></p>",
            "<script>if (a<b) { s = \"<br>\"; }</script>",
            "<p><br/><br /><img src=\"a\"></img><hr></hr></p>",
            "<p>2 < 3 and <b>bold</b></p>",
        )
        for (s in untouched) assertEquals(s, VoidTags.selfClose(s))
        assertEquals("<IMG SRC=\"a\" alt='x>y'/><p>t</p>", VoidTags.selfClose("<IMG SRC=\"a\" alt='x>y'><p>t</p>"))
        assertEquals("<html:br/>", VoidTags.selfClose("<html:br>"))
        // Deterministic: the same input always yields the same output, and a second pass changes nothing.
        val once = VoidTags.selfClose(oldEpub2)
        assertEquals(once, VoidTags.selfClose(once))
    }

    @Test
    fun `a valid self-closed title and prefixed attributes survive`() {
        val doc = parseXhtml(EpubFixtures.xhtml("t", """<p epub:type="bodymatter  chapter">Body text.</p>"""))
        assertTrue(doc.descendantsNamed("title").single().childNodes().isEmpty())
        assertEquals(setOf("bodymatter", "chapter"), doc.descendantsNamed("p").single().epubTypes())
        assertEquals(listOf("Body text."), texts("""<p epub:type="bodymatter  chapter">Body text.</p>"""))
    }

    @Test
    fun `epub type and role split on any whitespace`() {
        assertEquals(
            listOf("Kept."),
            texts("<p>Kept.</p><aside epub:type=\"note\n\tfootnote\">Hidden.</aside><div role=\" DOC-Footnote\tx \">Gone.</div>"),
        )
    }

    // --- EPUB 3 page breaks, DPUB-ARIA, footnotes ----------------------------------------------------------------

    @Test
    fun `page break markers vanish mid-sentence without losing word spacing`() {
        assertEquals(
            listOf("The end of the road was near.", "The end of the road was near.", "A long hyphenated word.", "Before. After."),
            texts(
                """<p>The end of the<span epub:type="pagebreak" id="p42" title="42">42</span> road was near.</p>
<p>The end of the <span role="doc-pagebreak" aria-label="42">42</span>road was near.</p>
<p>A long hyphen<span epub:type="pagebreak" title="43"/>ated word.</p>
<p>Before.</p><div epub:type="pagebreak" title="44">44</div><p>After.</p>""",
            ).let { listOf(it[0], it[1], it[2], it.drop(3).joinToString(" ")) },
        )
    }

    @Test
    fun `DPUB-ARIA note references, back links and note bodies are skipped`() {
        val out = texts(
            """<p>Text<a role="doc-noteref" href="#n1" id="r1">1</a> continues.</p>
<aside role="doc-footnote" id="n1"><p>Footnote body.<a role="doc-backlink" href="#r1">↩</a></p></aside>
<section role="doc-endnotes"><h2>Notes</h2><ol><li role="doc-endnote" id="e1"><p>End note body.</p></li></ol></section>
<div role="doc-footnote">Div note.</div>
<p epub:type="footnote">Paragraph note.</p>
<li epub:type="rearnote">Rear note.</li>
<p>See also<a epub:type="noteref" href="#e1">2</a>.</p>
<section><p>An untyped section stays.</p></section>
<div><p>An untyped div stays.</p></div>""",
        )
        assertEquals(listOf("Text continues.", "Notes", "See also.", "An untyped section stays.", "An untyped div stays."), out)
    }

    @Test
    fun `sup footnote markers are skipped`() {
        val markers = listOf("[1]", "(2)", "†", "‡", "*", "**", "§", "1, 2", "1–3", "12", "[*]")
        for (m in markers) assertEquals(m, listOf("A word here."), texts("<p>A word<sup>$m</sup> here.</p>"))
        assertEquals(listOf("A word here."), texts("""<p>A word<sup><a href="#n1">1</a></sup> here.</p>"""))
        assertEquals(listOf("He said so."), texts("<p>He said so.<sup>3</sup></p>"))
        // Brackets or a link make it a note even after a digit or a unit.
        assertEquals(listOf("In 1914 it began."), texts("<p>In 1914<sup>[4]</sup> it began.</p>"))
        assertEquals(listOf("Area in m here."), texts("""<p>Area in m<sup><a href="#n">2</a></sup> here.</p>"""))
    }

    @Test
    fun `exponents, ordinals and words in sup are kept`() {
        assertEquals(listOf("An area of 12 m2 only."), texts("<p>An area of 12 m<sup>2</sup> only.</p>"))
        assertEquals(listOf("About 103 people."), texts("<p>About 10<sup>3</sup> people.</p>"))
        assertEquals(listOf("A volume of 5 cm3 here."), texts("<p>A volume of 5 cm<sup>3</sup> here.</p>"))
        assertEquals(listOf("Raise x to xn now."), texts("<p>Raise x to x<sup>n</sup> now.</p>"))
        assertEquals(listOf("The 2nd and 1st and 3rd."), texts("<p>The 2<sup>nd</sup> and 1<sup>st</sup> and 3<sup>rd</sup>.</p>"))
        assertEquals(listOf("Some 4 km2 of land."), texts("<p>Some 4 km<sup>2</sup> of land.</p>"))
        assertEquals(listOf("Le XIXe siècle."), texts("<p>Le XIX<sup>e</sup> siècle.</p>"))
    }

    @Test
    fun `exponents in formulas are kept`() {
        assertEquals(listOf("So E = mc2 holds."), texts("<p>So E = mc<sup>2</sup> holds.</p>"))
        assertEquals(listOf("Expand (a + b)2 first."), texts("<p>Expand (a + b)<sup>2</sup> first.</p>"))
        assertEquals(listOf("Note that sin2x is small."), texts("<p>Note that sin<sup>2</sup>x is small.</p>"))
        assertEquals(listOf("Then (x-1)3 and (2x)2 and [n]2 and cos2 t."), texts("<p>Then (x-1)<sup>3</sup> and (2x)<sup>2</sup> and [n]<sup>2</sup> and cos<sup>2</sup> t.</p>"))
        assertEquals(listOf("So p = ab2 here."), texts("<p>So p = ab<sup>2</sup> here.</p>"))
        assertEquals(listOf("Nested ((a+b)c)2 too."), texts("<p>Nested ((a+b)c)<sup>2</sup> too.</p>"))
    }

    @Test
    fun `note numbers after words and asides are still skipped`() {
        assertEquals(listOf("A word here."), texts("<p>A word<sup>2</sup> here.</p>"))
        assertEquals(listOf("He said it again."), texts("<p>He said it<sup>2</sup> again.</p>"))
        assertEquals(listOf("He said."), texts("<p>He said.<sup>3</sup></p>"))
        assertEquals(listOf("He arrived (late)."), texts("<p>He arrived (late)<sup>1</sup>.</p>"))
        assertEquals(listOf("First printed (1998) in Paris."), texts("<p>First printed (1998)<sup>2</sup> in Paris.</p>"))
        // Prose hyphens, slashes and asides are not operators or formulas.
        assertEquals(listOf("A co-op and and/or here."), texts("<p>A co-op<sup>4</sup> and and/or<sup>5</sup> here.</p>"))
        assertEquals(listOf("It was (well-known) and (see p. 3) then."), texts("<p>It was (well-known)<sup>6</sup> and (see p. 3)<sup>7</sup> then.</p>"))
    }

    // --- tables, captions, scene breaks --------------------------------------------------------------------------

    @Test
    fun `table rows read as one block per row and cells never run together`() {
        val xhtml = EpubFixtures.xhtml(
            "t",
            """<table id="t1"><caption>Table 1. Prices</caption>
<thead><tr><th>Item</th><th>Price</th></tr></thead>
<tbody>
<tr id="r1"><td id="c1">Alpha</td><td><span id="s1">Beta</span></td></tr>
<tr><td><p>Block one</p></td><td>Plain cell</td></tr>
<tr><td></td><td>Only <em>one</em> cell</td></tr>
<tr><td>Note<sup>1</sup></td><td>10 m<sup>2</sup></td></tr>
</tbody></table>""",
        )
        val out = blocks(xhtml)
        assertEquals(
            listOf("Table 1. Prices", "Item · Price", "Alpha · Beta", "Block one", "Plain cell", "Only one cell", "Note · 10 m2"),
            out.map { it.text },
        )
        assertTrue(out.all { it.kind == BlockKind.PARAGRAPH })
        assertFalse(out.any { "AlphaBeta" in it.text })
        val anchors = XhtmlBlockExtractor.extractWithAnchors(xhtml)
        assertEquals(0, anchors.anchors["t1"])
        for (id in listOf("r1", "c1", "s1")) assertEquals(id, 2, anchors.anchors[id])
    }

    @Test
    fun `figure captions are standalone blocks`() {
        assertEquals(
            listOf("Before the figure", "Figure 2: A map", "After.", "Loose text", "Caption", "more"),
            texts(
                """<p>Before the figure</p><figure><img src="a.png"/><figcaption>Figure 2: A map</figcaption></figure><p>After.</p>
<div>Loose text<figcaption>Caption</figcaption>more</div>""",
            ),
        )
    }

    @Test
    fun `a scene break rule ends the text before it`() {
        assertEquals(
            listOf("Scene one ends.", "Scene two begins.", "Third.", "Fourth."),
            texts("""<div>Scene one ends.<hr/>Scene two begins.</div><div>Third.<hr class="scene">Fourth.</div>"""),
        )
    }

    // --- OPF and TOC ---------------------------------------------------------------------------------------------

    private val docs = listOf(
        Doc("c1", "c1.xhtml", "<p>First chapter text.</p>"),
        Doc("c2", "c2.xhtml", "<p>Second chapter text.</p>"),
    )

    private fun navDoc(navs: String) = EpubFixtures.xhtml("nav", navs)

    private val links = """<ol><li><a href="c1.xhtml">One</a></li><li><a href="c2.xhtml#s">Two</a></li></ol>"""

    @Test
    fun `a nav with role doc-toc is the contents`() {
        val landmarks = """<nav epub:type="landmarks"><ol><li><a href="c2.xhtml">Landmark</a></li></ol></nav>"""
        val file = TocFixtures.book(tmp.root, "role", docs, nav = navDoc("""$landmarks<nav role="doc-toc">$links</nav>"""))
        val chapters = BookIndexer.index(file).chapters
        assertEquals(listOf("One", "Two"), chapters.map { it.title })
        assertEquals(listOf("One" to null, "Two" to "s"), BookIndexer.toc(file, chapters).map { it.title to it.fragmentId })
    }

    @Test
    fun `without a typed toc nav the first untyped nav with a list is the contents`() {
        val nav = navDoc(
            """<nav epub:type="landmarks"><ol><li><a href="c2.xhtml">Landmark</a></li></ol></nav>
<nav><h1>Contents</h1>$links</nav>""",
        )
        val file = TocFixtures.book(tmp.root, "untyped", docs, nav = nav)
        val chapters = BookIndexer.index(file).chapters
        assertEquals(listOf("One", "Two"), chapters.map { it.title })
        assertEquals(listOf("One@0", "Two@1"), BookIndexer.toc(file, chapters).map { "${it.title}@${it.chapterIndex}" })
    }

    @Test
    fun `a nav label after an unclosed image is not lost`() {
        val nav = navDoc("""<nav epub:type="toc"><ol><li><a href="c1.xhtml"><img src="i.png">One</a></li><li><a href="c2.xhtml">Two</a></li></ol></nav>""")
        val file = TocFixtures.book(tmp.root, "navimg", docs, nav = nav)
        assertEquals(listOf("One", "Two"), BookIndexer.index(file).chapters.map { it.title })
    }

    @Test
    fun `OPF properties split on any whitespace and an id-only cover image is a fallback`() {
        fun opf(manifest: String, meta: String = "") = mapOf(
            "META-INF/container.xml" to EpubFixtures.container("content.opf"),
            "content.opf" to """<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
<dc:title>T</dc:title>$meta</metadata><manifest>$manifest
<item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/></spine></package>""",
        )
        val nav = """<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="scripted${"\t"}nav
 svg"/>"""
        val idOnly = """<item id="Cover-Image" href="img/c.jpg" media-type="image/jpeg"/>"""
        val other = """<item id="pic" href="img/p.jpg" media-type="image/jpeg"/>"""

        val withNav = OpfParser.parse(EpubArchive(EpubFixtures.write(tmp.root, "a.epub", opf(nav + idOnly))))
        assertEquals("nav.xhtml", withNav.navHref)
        assertEquals(setOf("scripted", "nav", "svg"), withNav.manifest.getValue("nav").properties)
        assertEquals("img/c.jpg", withNav.coverHref)

        // An explicit EPUB 2 cover wins over the id convention.
        val meta = OpfParser.parse(EpubArchive(EpubFixtures.write(tmp.root, "b.epub", opf(idOnly + other, """<meta name="cover" content="pic"/>"""))))
        assertEquals("img/p.jpg", meta.coverHref)
        // No declaration and no such id: no cover.
        assertNull(OpfParser.parse(EpubArchive(EpubFixtures.write(tmp.root, "c.epub", opf(other)))).coverHref)
    }
}
