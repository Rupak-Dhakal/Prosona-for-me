package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v1.6.2: geometry-aware PDF reading. Pages are laid out by hand in points (body 10 pt, 12 pt line step). */
class PdfLayoutAnalyzerTest {
    /** One run of text, half an em per character. */
    private fun run(text: String, x: Float, y: Float, size: Float = 10f, bold: Boolean = false) =
        PdfTextSpan(text, x, y, text.length * size * 0.5f, size, size, bold)

    /** Body lines from [y0], one per 12 pt; a line starting with two spaces is indented by 18 pt. */
    private fun column(x: Float, y0: Float, vararg lines: String): List<PdfTextSpan> = lines.mapIndexed { i, l ->
        val indent = l.startsWith("  ")
        run(l.trim(), if (indent) x + 18f else x, y0 + 12f * i)
    }

    private fun page(index: Int, spans: List<PdfTextSpan>, text: String = "ignored plain text") =
        PdfPageText(index, text, PdfPageLayout(612f, 792f, spans))

    private fun clean(vararg pages: PdfPageText): List<RawBlock> = PdfTextCleaner.clean(pages.toList())

    private fun texts(blocks: List<RawBlock>): List<String> = blocks.map { it.text }

    @Test
    fun `a single column reads in paragraphs by indent, with no split for dialogue or verse`() {
        val spans = column(
            72f, 100f,
            "  It was a bright cold day in April, and the clocks were",
            "striking thirteen. Winston Smith, his chin nuzzled into his",
            "breast, slipped quickly through the glass doors of the hall.",
            "  Outside, even through the shut window-pane, the world looked",
            "cold. Down in the street little eddies of wind were whirling",
            "dust and torn paper into spirals.",
            "  “Yes,” he said.",
            "  “No,” she said.",
            "The rain fell on the roofs and on the road",
            "and on the long grey fields beyond the town",
        )
        val blocks = clean(page(0, spans))
        assertEquals(
            listOf(
                "It was a bright cold day in April, and the clocks were striking thirteen. Winston Smith, his chin " +
                    "nuzzled into his breast, slipped quickly through the glass doors of the hall.",
                "Outside, even through the shut window-pane, the world looked cold. Down in the street little eddies " +
                    "of wind were whirling dust and torn paper into spirals.",
                "“Yes,” he said.",
                "“No,” she said.",
                "The rain fell on the roofs and on the road and on the long grey fields beyond the town",
            ),
            texts(blocks),
        )
        assertTrue(blocks.all { it.kind == BlockKind.PARAGRAPH })
    }

    @Test
    fun `two columns read left then right under a full-width title`() {
        val spans = listOf(run("The Two Column Article", 150f, 72f, size = 18f)) +
            column(
                72f, 110f,
                "Left column text begins here and it",
                "keeps going for a few more lines to",
                "fill the column with honest prose and",
                "then the sentence runs on into the",
                "next column without a full stop at",
                "the very bottom of the first column",
            ) +
            column(
                320f, 110f,
                "and finishes over here in the right",
                "column. A second sentence follows on",
                "in the same paragraph for a while",
                "and the right column ends here too.",
            )
        // Content-stream order interleaved, as a PDF may draw it: the analyzer orders by geometry.
        val blocks = clean(page(0, spans.sortedBy { it.y }))
        assertEquals(BlockKind.HEADING, blocks.first().kind)
        assertEquals(
            listOf(
                "The Two Column Article",
                "Left column text begins here and it keeps going for a few more lines to fill the column with honest " +
                    "prose and then the sentence runs on into the next column without a full stop at the very bottom " +
                    "of the first column and finishes over here in the right column. A second sentence follows on in " +
                    "the same paragraph for a while and the right column ends here too.",
            ),
            texts(blocks),
        )
    }

    @Test
    fun `columns whose baselines do not line up still read column by column`() {
        val left = listOf(
            "The left column is set on one grid of",
            "baselines while the right column is set",
            "on another one, half a line lower than",
            "this one, so no row holds both of them",
            "and still the left column must be read",
            "first, from its top line to its bottom.",
        )
        val right = listOf(
            "Then the right column follows with its",
            "own lines, which belong after the left",
            "column and never between its lines, so",
            "the reading order stays right for TTS.",
        )
        val spans = left.mapIndexed { i, t -> run(t, 72f, 110f + 12f * i) } +
            right.mapIndexed { i, t -> run(t, 320f, 116f + 12f * i) }
        val text = texts(clean(page(0, spans.sortedBy { it.y }))).joinToString(" ")
        assertEquals((left + right).joinToString(" "), text)
    }

    @Test
    fun `a two-column book keeps its running header and page numbers at the page edges`() {
        val pages = (0 until 3).map { i ->
            page(
                i,
                listOf(run("THE COLUMN BOOK", 250f, 40f, size = 9f)) +
                    column(
                        72f, 80f,
                        "  Page ${i + 1} opens with a sentence in the",
                        "left column that goes on for several",
                        "lines of text before it is finished at",
                        "the foot of the left column, page ${i + 1}.",
                    ) +
                    column(
                        320f, 80f,
                        "  The right column of page ${i + 1} holds a",
                        "second paragraph that also runs for a",
                        "few lines and then it ends right here",
                        "at the bottom of the column, page ${i + 1}.",
                    ) +
                    run("${i + 1}", 300f, 760f, size = 9f),
            )
        }
        val text = texts(PdfTextCleaner.clean(pages))
        assertEquals(6, text.size)
        assertTrue(text.none { "COLUMN BOOK" in it || it.all(Char::isDigit) })
        assertTrue(text[0].startsWith("Page 1 opens") && text[1].startsWith("The right column of page 1"))
    }

    @Test
    fun `three columns read in order`() {
        val spans = column(
            50f, 100f,
            "  Alpha column opens the page",
            "with a few words of its own",
            "and then it carries on for",
            "a while before it ends here.",
        ) + column(
            230f, 100f,
            "  Beta column starts a fresh",
            "paragraph with more words in",
            "it, and it too goes on for a",
            "line or so and then stops.",
        ) + column(
            410f, 100f,
            "  Gamma column is the last of",
            "the three and it says goodbye",
            "to the reader in a friendly",
            "way at the end of the page.",
        )
        assertEquals(
            listOf(
                "Alpha column opens the page with a few words of its own and then it carries on for a while before it ends here.",
                "Beta column starts a fresh paragraph with more words in it, and it too goes on for a line or so and then stops.",
                "Gamma column is the last of the three and it says goodbye to the reader in a friendly way at the end of the page.",
            ),
            texts(clean(page(0, spans))),
        )
    }

    @Test
    fun `a bottom footnote follows the paragraph it interrupts, which runs on to the next page`() {
        val first = column(
            72f, 100f,
            "  The opening paragraph of the chapter makes",
        ) + listOf(
            run("a claim worth checking", 72f, 112f),
            run("1", 182f, 109f, size = 6f), // a raised marker
            run("and keeps on going here", 186f, 112f),
        ) + column(
            72f, 124f,
            "for a while, and the sentence runs on past",
            "the end of",
        ) + listOf(
            run("1 A note about the claim, printed small.", 72f, 700f, size = 8f),
            run("1", 300f, 760f, size = 9f), // the page number
        )
        val second = column(
            72f, 100f,
            "the page and finishes on the next one.",
            "  A fresh paragraph starts here and ends.",
        ) + run("2", 300f, 760f, size = 9f)
        val blocks = clean(page(0, first), page(1, second))
        assertEquals(
            listOf(
                "The opening paragraph of the chapter makes a claim worth checking and keeps on going here for a " +
                    "while, and the sentence runs on past the end of the page and finishes on the next one.",
                "1 A note about the claim, printed small.",
                "A fresh paragraph starts here and ends.",
            ),
            texts(blocks),
        )
    }

    @Test
    fun `table rows read cell by cell`() {
        val spans = listOf(
            run("Here is a short table of the planets.", 72f, 100f),
            run("Planet", 72f, 124f), run("Moons", 200f, 124f), run("Distance", 300f, 124f),
            run("Mercury", 72f, 136f), run("0", 200f, 136f), run("0.39 AU", 300f, 136f),
            run("Earth", 72f, 148f), run("1", 200f, 148f), run("1.00 AU", 300f, 148f),
            run("The table ends and the prose goes on.", 72f, 172f),
        )
        val blocks = clean(page(0, spans))
        assertEquals(
            listOf(
                "Here is a short table of the planets.",
                "Planet · Moons · Distance",
                "Mercury · 0 · 0.39 AU",
                "Earth · 1 · 1.00 AU",
                "The table ends and the prose goes on.",
            ),
            texts(blocks),
        )
        assertTrue(blocks.all { it.kind == BlockKind.PARAGRAPH })
    }

    @Test
    fun `a large font line and a bold line after a gap are headings`() {
        val spans = listOf(run("The Long Night Falls", 72f, 80f, size = 16f)) +
            column(
                72f, 110f,
                "  The wind came down from the hills that night and",
                "it brought the snow with it, thick and soft and grey.",
                "  Nobody in the village slept well before the dawn.",
            ) +
            run("Of Ships and Sealing Wax", 72f, 190f, bold = true) +
            column(
                72f, 202f,
                "  In the morning the harbour was frozen from end to",
                "end, and the boats sat in the ice like toys on a shelf.",
            ) +
            run("T", 72f, 260f, size = 30f) // a drop cap is no heading
        val blocks = clean(page(0, spans))
        assertEquals(
            listOf("The Long Night Falls", "Of Ships and Sealing Wax"),
            blocks.filter { it.kind == BlockKind.HEADING }.map { it.text },
        )
        assertEquals(BlockKind.HEADING, blocks[0].kind)
        assertEquals("The wind came down from the hills that night and it brought the snow with it, thick and soft and grey.", blocks[1].text)
        assertEquals(BlockKind.HEADING, blocks[3].kind)
    }

    @Test
    fun `running headers and page numbers are stripped as on the plain path`() {
        val pages = (0 until 4).map { i ->
            page(
                i,
                listOf(run("A HISTORY OF THINGS", 220f, 40f, size = 9f)) +
                    column(
                        72f, 80f,
                        "  Page ${i + 1} has its own sentence about the long story",
                        "of the long book, and sentence ${i + 1} ends on this page.",
                    ) +
                    run("${i + 1}", 300f, 760f, size = 9f),
            )
        }
        val text = texts(PdfTextCleaner.clean(pages))
        assertEquals(4, text.size)
        assertTrue(text.none { "HISTORY" in it })
        assertTrue(text.all { it.startsWith("Page ") && it.endsWith("on this page.") })
    }

    @Test
    fun `a page with no text in its layout is scanned or empty, and falls back to the plain text`() {
        assertEquals(listOf(null, null), PdfLayoutAnalyzer.analyze(listOf(null, PdfPageLayout(612f, 792f, emptyList()))))
        val blank = PdfPageLayout(612f, 792f, listOf(PdfTextSpan("  ", 72f, 100f, 10f, 10f, 10f)))
        assertNull(PdfLayoutAnalyzer.analyze(listOf(blank)).single())

        val scanned = PdfDocumentInput(
            title = "Scan",
            author = null,
            languageTag = "en",
            pages = (0 until 20).map { PdfPageText(it, "", PdfPageLayout(612f, 792f, emptyList())) },
        )
        try {
            PdfChapterBuilder.build(scanned, "scan.pdf")
            fail("a scan has no text to read")
        } catch (e: PdfRejectedException) {
            assertEquals(PdfRejection.SCANNED_OR_EMPTY, e.reason)
        }

        // An empty layout reads the page's plain text exactly as before v1.6.2.
        val plain = "First paragraph ends here.\n\nSecond paragraph starts here."
        assertEquals(
            PdfTextCleaner.clean(listOf(PdfPageText(0, plain))),
            PdfTextCleaner.clean(listOf(PdfPageText(0, plain, PdfPageLayout(612f, 792f, emptyList())))),
        )
    }

    @Test
    fun `analysis is a pure function of the spans`() {
        val spans = column(72f, 110f, "One line of text that is long enough", "and another one that follows it here") +
            column(320f, 110f, "a third line set in a second column", "and the fourth one closes it all off.") +
            column(72f, 134f, "more words in the first column here", "and even more words to fill it out") +
            column(320f, 134f, "while the second column keeps pace", "with its own words until the end.")
        val pages = listOf(PdfPageLayout(612f, 792f, spans), PdfPageLayout(612f, 792f, spans.reversed()))
        val a = PdfLayoutAnalyzer.analyze(pages)
        assertEquals(a, PdfLayoutAnalyzer.analyze(pages))
        assertEquals(a[0], a[1])
        assertFalse(a[0]!!.any { it.role == PdfLineRole.TABLE_ROW })
        assertEquals(10f, PdfLayoutAnalyzer.bodyFontSize(pages))
    }

    // --- QA regressions: margin rows that belong to the columns, columns that do not stand side by side -----------

    @Test
    fun `subheadings over both columns, set off by a gap, stay at the head of their own columns`() {
        val spans = listOf(run("1. Introduction", 72f, 100f, bold = true), run("2. Methods", 320f, 100f, bold = true)) +
            column(
                72f, 130f,
                "  The introduction opens the article in",
                "the left column and it goes on for a",
                "few more lines of quite ordinary prose",
                "until it is done at the column foot.",
            ) +
            column(
                320f, 130f,
                "  The methods are described over here in",
                "the right column and they also take a",
                "few lines of equally ordinary prose to",
                "explain before this column is done too.",
            )
        val blocks = clean(page(0, spans))
        assertEquals(
            listOf(
                "1. Introduction",
                "The introduction opens the article in the left column and it goes on for a few more lines of quite " +
                    "ordinary prose until it is done at the column foot.",
                "2. Methods",
                "The methods are described over here in the right column and they also take a few lines of equally " +
                    "ordinary prose to explain before this column is done too.",
            ),
            texts(blocks),
        )
        assertEquals(listOf(BlockKind.HEADING, BlockKind.PARAGRAPH, BlockKind.HEADING, BlockKind.PARAGRAPH), blocks.map { it.kind })
    }

    @Test
    fun `a separated last line of the left column is read before the right column`() {
        val spans = column(
            72f, 100f,
            "  The left column holds a paragraph that",
            "runs for several lines of plain prose",
            "and keeps on going a little bit longer",
            "than the column beside it on this page.",
        ) + run("A closing line stands alone down here.", 72f, 172f) +
            column(
                320f, 100f,
                "  The right column begins its own story",
                "with a fresh paragraph that is shorter",
                "and ends well above the closing line.",
            )
        assertEquals(
            listOf(
                "The left column holds a paragraph that runs for several lines of plain prose and keeps on going a " +
                    "little bit longer than the column beside it on this page.",
                "A closing line stands alone down here.",
                "The right column begins its own story with a fresh paragraph that is shorter and ends well above the " +
                    "closing line.",
            ),
            texts(clean(page(0, spans))),
        )
    }

    @Test
    fun `a right-set epigraph above narrower prose and dialogue does not split the page into columns`() {
        // Two epigraph lines ending at the right margin, then dialogue that never reaches the middle of the page, with a
        // few full-width lines of narrative: few enough to cross a corridor, so the empty strip beside the dialogue
        // looked like a gutter with the epigraph as a second column, read after the dialogue lines beside it.
        val epigraph = listOf("Whoever fights monsters should see to it", "that he does not become a monster too.")
            .mapIndexed { i, l -> run(l, 540f - l.length * 5f, 100f + 12f * i) }
        val dialogue = listOf(
            "  “Where did you go?” she asked him.",
            "  “Out to the old mill,” he said then.",
            "  The rain had not stopped since noon, and the wind kept pulling hard at the shutters of the old house.",
            "  “Not quite alone,” he said, smiling.",
            "  “Who was with you there, then?”",
            "  “A friend of mine from the village.”",
            "  “Which friend? Tell me his name.”",
            "  Outside, a dog barked twice in the muddy yard and then fell silent again under the dripping eaves.",
            "  “I know everyone in the village.”",
            "  “Not this one,” he said, and stood.",
            "  “Sit down. You owe me a real answer.”",
            "  For a long while neither of them spoke, and the clock on the kitchen wall went on ticking in the dark.",
            "  “You always say that to me,” she said.",
            "  “And I always keep it,” he replied.",
            "  She did not believe him, not at all.",
        )
        val blocks = texts(clean(page(0, epigraph + column(72f, 136f, *dialogue.toTypedArray()))))
        assertEquals("Whoever fights monsters should see to it that he does not become a monster too.", blocks.first())
        // Every line below follows, in order (all equally indented, so they read as one run of lines).
        assertEquals(dialogue.joinToString(" ") { it.trim() }, blocks.drop(1).joinToString(" "))
    }

    @Test
    fun `a run with neither a font size nor a height is read at the body size, not dropped`() {
        val spans = column(72f, 100f, "A first line of the body text here,", "a second line that goes on further,") +
            PdfTextSpan("and an unsized last line of text.", 72f, 124f, 165f, 0f, 0f, false)
        assertEquals(
            listOf("A first line of the body text here, a second line that goes on further, and an unsized last line of text."),
            texts(clean(page(0, spans))),
        )
    }
}
