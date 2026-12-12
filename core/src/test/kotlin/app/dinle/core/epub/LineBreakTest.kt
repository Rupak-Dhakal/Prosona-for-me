package app.dinle.core.epub

import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * v1.5.3: `<br>` is a '\n' inside its block, and the text is otherwise exactly what v1.5.2 stored (a `<br>` was one
 * space), so no offset moves.
 */
class LineBreakTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun extract(body: String): List<RawBlock> = XhtmlBlockExtractor.extract(EpubFixtures.xhtml("t", body))

    private fun single(body: String): String = extract(body).single().text

    /** The block as v1.5.2 stored it: each '\n' was a space. */
    private fun v152(text: String): String = text.replace('\n', ' ')

    @Test
    fun aDramatisPersonaeListKeepsOneNameALine() {
        val text = single(
            """<p class="drama">HAMLET, Prince of Denmark.<br/>CLAUDIUS, King of Denmark.<br/>POLONIUS, Lord Chamberlain.<br/></p>""",
        )
        assertEquals("HAMLET, Prince of Denmark.\nCLAUDIUS, King of Denmark.\nPOLONIUS, Lord Chamberlain.", text)
        assertFalse(text.endsWith("\n"))
        assertEquals("HAMLET, Prince of Denmark. CLAUDIUS, King of Denmark. POLONIUS, Lord Chamberlain.", v152(text))
    }

    @Test
    fun sourceIndentationAroundBreaksIsNotALine() {
        val text = single(
            """<p class="drama">
                  HAMLET, son to the late King.<br/>
                  CLAUDIUS, King of Denmark.<br />
               </p>""",
        )
        assertEquals("HAMLET, son to the late King.\nCLAUDIUS, King of Denmark.", text)
    }

    @Test
    fun edgeCasesCollapseAndTrimLikeTheSpacesTheyWere() {
        // input → (v1.5.3 text, v1.5.2 text)
        val cases = listOf(
            "<p>A<br/>B</p>" to ("A\nB" to "A B"),
            "<p>A<br/><br/>B</p>" to ("A\nB" to "A B"),
            "<p>A<br/> <br/>  <br/>B</p>" to ("A\nB" to "A B"),
            "<p>A<br/></p>" to ("A" to "A"),
            "<p><br/>A</p>" to ("A" to "A"),
            "<p><br/><br/>A<br/><br/></p>" to ("A" to "A"),
            "<p>A <br/> B</p>" to ("A\nB" to "A B"),
            "<p><span>A<br/>B</span></p>" to ("A\nB" to "A B"),
            "<p><i>A<br/>B</i></p>" to ("A\nB" to "A B"),
            "<p><em>A</em><br/><em>B</em></p>" to ("A\nB" to "A B"),
            "<p><span>x <b>A<br/></b>B</span> y</p>" to ("x A\nB y" to "x A B y"),
        )
        for ((xhtml, expected) in cases) {
            val (now, before) = expected
            val text = single(xhtml)
            assertEquals(xhtml, now, text)
            assertEquals("$xhtml keeps the v1.5.2 text", before, v152(text))
            assertEquals("$xhtml keeps its length", before.length, text.length)
        }
    }

    @Test
    fun aBlockOfBreaksAloneIsNoBlock() {
        assertEquals(listOf("A", "B"), extract("<p>A</p><p><br/><br/></p><p> <br/> </p><p>B</p>").map { it.text })
        assertEquals(listOf("A", "B"), extract("<div><p>A</p><br/><p>B</p></div>").map { it.text })
    }

    @Test
    fun proseKeepsCollapsingSourceNewlinesToSpaces() {
        val text = single("<p>It was the best\n      of times, it was\r\n  the worst\tof times.</p>")
        assertEquals("It was the best of times, it was the worst of times.", text)
        assertFalse(text.contains('\n'))
    }

    @Test
    fun aWhitespaceCharTheCleanerKeepsFallsBackToTheV152Text() {
        // U+2003 is no regex \s, so v1.5.2 kept it; a line trim would drop it and shift offsets. The block then keeps
        // its v1.5.2 text exactly rather than move one offset.
        val text = single("<p>A <br/>B</p>")
        assertEquals("A  B", text)
    }

    @Test
    fun headingsAndPreformattedBlocksBreakToo() {
        val blocks = extract("<h1>ACT I<br/>Elsinore</h1><pre>line one<br/>line two</pre>")
        assertEquals(listOf("ACT I\nElsinore", "line one\nline two"), blocks.map { it.text })
        assertEquals(listOf(BlockKind.HEADING, BlockKind.PREFORMATTED), blocks.map { it.kind })
    }

    @Test
    fun anchorsLandOnTheSameBlocksAndOffsetsAsBefore() {
        val body = """<p id="cast">HAMLET, Prince of Denmark.<br/><span id="claudius">CLAUDIUS, King.</span><br/></p>""" +
            """<p id="barnardo">BARNARDO.<br/>Who’s there?<br/></p><p id="end">End.</p>"""
        val walked = XhtmlBlockExtractor.extractWithAnchors(EpubFixtures.xhtml("t", body))
        assertEquals(XhtmlBlockExtractor.extract(EpubFixtures.xhtml("t", body)), walked.blocks)
        assertEquals(mapOf("cast" to 0, "claudius" to 0, "barnardo" to 1, "end" to 2), walked.anchors)
        // v1.5.2 offsets: "HAMLET, Prince of Denmark. CLAUDIUS, King." (42) + 1, then "BARNARDO. Who’s there?" (22) + 1.
        assertEquals(mapOf("cast" to 0, "claudius" to 0, "barnardo" to 43, "end" to 66), walked.charOffsets())
    }

    @Test
    fun assembledSpeakerCuesAndVerseKeepV152OffsetsSegmentsAndSpeakText() {
        val blocks = extract(
            "<p>BARNARDO.<br/>Who’s there?<br/></p>" +
                "<p>FRANCISCO.<br/>For this relief much thanks.<br/>’Tis bitter cold,<br/>And I am sick at heart.<br/></p>",
        )
        assertEquals(
            listOf("BARNARDO.\nWho’s there?", "FRANCISCO.\nFor this relief much thanks.\n’Tis bitter cold,\nAnd I am sick at heart."),
            blocks.map { it.text },
        )
        val now = BookIndexer.assemble(0, blocks, BookLanguage.EN)
        val before = BookIndexer.assemble(0, blocks.map { RawBlock(it.kind, v152(it.text)) }, BookLanguage.EN)
        assertSameOffsets(before, now)
        // Display segments never begin or end on a line break; speech has no '\n'.
        for (seg in now.segments) {
            val shown = now.text.substring(seg.start, seg.end)
            assertEquals(shown.trim(), shown)
            assertFalse(seg.speakText.contains('\n'))
        }
        // As in v1.5.2: the short cue merges into the next piece and "’Tis" opens no sentence, so this is one segment
        // over four display lines, spoken as one line.
        val verse = now.segments.first { "’Tis" in now.text.substring(it.start, it.end) }
        assertEquals(
            "FRANCISCO.\nFor this relief much thanks.\n’Tis bitter cold,\nAnd I am sick at heart.",
            now.text.substring(verse.start, verse.end),
        )
        assertEquals("FRANCISCO. For this relief much thanks. 'Tis bitter cold, And I am sick at heart.", verse.speakText)
    }

    @Test
    fun aHeadingWithABreakIsAOneLineChapterTitle() {
        val file = TocFixtures.book(
            tmp.root,
            "Play",
            listOf(
                TocFixtures.Doc("act1", "act1.xhtml", "<h1>ACT I<br/>Elsinore</h1><p>BARNARDO.<br/>Who’s there?</p>"),
                TocFixtures.Doc("act2", "act2.xhtml", "<h2><br/>ACT II<br/><br/></h2><p>Text.</p>"),
            ),
        )
        val book = BookIndexer.index(file)
        assertEquals(listOf("ACT I Elsinore", "ACT II"), book.chapters.map { it.title })
        // The chapter body keeps the break, and charCount is the displayed text's length.
        val text = BookIndexer.chapterText(file, book.chapters[0], BookLanguage.EN)
        assertEquals("ACT I\nElsinore\nBARNARDO.\nWho’s there?", text.text)
        assertEquals(text.text.length, book.chapters[0].charCount)
    }

    private fun assertSameOffsets(before: ChapterText, now: ChapterText) {
        assertEquals(before.text.length, now.text.length)
        assertEquals(before.text, v152(now.text).let { flat ->
            // Only '\n' inside blocks changed; the separators between blocks were '\n' already.
            val chars = flat.toCharArray()
            now.blocks.zipWithNext().forEach { (a, _) -> chars[a.end] = '\n' }
            String(chars)
        })
        assertEquals(before.blocks, now.blocks)
        assertEquals(before.segments, now.segments)
        assertTrue(now.segments.isNotEmpty())
    }
}
