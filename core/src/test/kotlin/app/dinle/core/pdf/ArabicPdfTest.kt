package app.dinle.core.pdf

import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.8.0 Wave B: an Arabic page is painted from left to right, last letter first. The glyph lists below follow what
 * Chrome, LibreOffice and older tools really write; the same files were read through desktop PDFBox when this was built.
 */
class ArabicPdfTest {
    private val size = 10f
    private val advance = 5f

    /** One painted line: each character of [visual] a glyph, from [x] to the right. */
    private fun painted(visual: String, y: Float, x: Float = 0f, size: Float = this.size): List<PdfGlyph> =
        visual.mapIndexed { i, c -> PdfGlyph(c.toString(), x + i * advance, y, advance, size, size) }

    private fun line(glyphs: List<PdfGlyph>): String =
        PdfLayoutAnalyzer.analyze(listOf(PdfPageLayout(400f, 600f, emptyList(), RtlPdfText.spans(glyphs))), rtl = true).single()!!.joinToString("\n") { it.text }

    private fun page(index: Int, glyphs: List<PdfGlyph>, text: String = ""): PdfPageText =
        PdfPageText(index, text, PdfPageLayout(400f, 600f, RtlPdfText.spans(glyphs), RtlPdfText.spans(glyphs)))

    private fun mirror(c: Char): Char = "()«»".indexOf(c).let { if (it < 0) c else "()«»"[it xor 1] }

    /** How a purely Arabic [text] looks on the page, for tests that are not about the order itself. */
    private fun paint(text: String): String = text.reversed().map(::mirror).joinToString("")

    @Test
    fun aLineIsReadFromItsRightWithLatinWordsAndNumbersAsTheyStand() {
        val visual = ".London ىلإ 1995-1990 نيب رفاس مث %50 ةبسنب Moby Dick, 1851 أرق"
        val read = "قرأ Moby Dick, 1851 بنسبة 50% ثم سافر بين 1990-1995 إلى London."
        assertEquals(read, line(painted(visual, 50f)))
        // The same glyphs drawn one by one from the right, as some tools do.
        assertEquals(read, line(painted(visual, 50f).reversed()))
        assertEquals("في ١٥/٣/٢٠٢٤ و10:30", line(painted("10:30و ١٥/٣/٢٠٢٤ يف", 50f)))
        assertEquals("London.", line(painted(".London", 50f)))
        assertEquals("The word كتاب means book.", line(painted("The word باتك means book.", 50f)))
    }

    /** One font stores the bracket it shows, another the one it means. */
    @Test
    fun bracketsFaceTheirWords() {
        for (visual in listOf(".«معن» لاق (لوألا)", ".»معن« لاق )لوألا(")) {
            assertEquals("(الأول) قال «نعم».", line(painted(visual, 50f)))
        }
    }

    @Test
    fun shapedGlyphsAndLooseHarakatBecomeWords() {
        // ﻡﻼﺳ: three glyphs, four letters.
        assertEquals("سلام", line(painted("ﻡﻼﺳ", 50f)))
        // دَرَس with each fatha a glyph of no width over its letter, raised, wherever the stream puts it.
        val letters = painted("سرد", 50f)
        val marks = listOf(PdfGlyph("َ", 7f, 47f, 0f, 3f, size), PdfGlyph("َ", 12f, 47f, 0f, 3f, size))
        assertEquals("دَرَس", line(letters + marks))
        assertEquals("دَرَس", line(marks + letters))
        // Shadda and its vowel keep to their letter.
        assertEquals("يًّا", line(painted("اي", 50f) + listOf(PdfGlyph("ً", 7f, 45f, 0f, 3f, size), PdfGlyph("ّ", 7f, 47f, 0f, 3f, size))).let { java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFC) })
    }

    /** `/ActualText` is in reading order already, whatever the glyph looks like. */
    @Test
    fun theFilesOwnTextWinsOverTheLookOfAGlyph() {
        val glyphs = listOf(
            PdfGlyph("م", 0f, 50f, 5f, size, size),
            PdfGlyph("لا", 5f, 50f, 7f, size, size, actual = true),
            PdfGlyph("س", 12f, 50f, 5f, size, size),
            PdfGlyph(")", 17f, 50f, 3f, size, size),
            PdfGlyph(" ", 20f, 50f, 3f, size, size),
            PdfGlyph("25 كم", 23f, 50f, 20f, size, size, actual = true),
        )
        assertEquals("25 كم (سلام", line(glyphs))
    }

    @Test
    fun columnsIndentsAndCellsStartOnTheRight() {
        val right = "جلس الرجل عند النافذة ينظر"
        val left = "ثم عاد إلى البيت مع أخيه"
        val rows = (0 until 5).flatMap { i ->
            painted(paint(left), 100f + 14 * i, x = 20f) + painted(paint(right), 100f + 14 * i, x = 220f)
        }
        assertEquals((List(5) { right } + List(5) { left }).joinToString("\n"), line(rows))

        val table = painted(paint("العمر"), 50f, x = 100f) + painted(paint("الاسم"), 50f, x = 300f) +
            painted("25", 64f, x = 115f) + painted(paint("سمير"), 64f, x = 305f)
        assertEquals("الاسم · العمر\nسمير · 25", line(table))
    }

    @Test
    fun aBookGetsItsHeadingsParagraphsAndPageNumbers() {
        val names = listOf("الأول", "الثاني", "الثالث")
        fun body(n: Int) = "كان المساء ${names[n - 1]} كله وكانت المصابيح تضيء الشارع الطويل من بعيد"
        fun glyphs(n: Int) = painted(paint("الفصل ${names[n - 1]}"), 40f, x = 300f, size = 16f) +
            painted(paint(body(n)), 90f, x = 385f - body(n).length * advance) +
            painted(paint("ثم نام فيه الجميع؟ ${names[n - 1]}؟"), 104f, x = 385f - (20 + names[n - 1].length) * advance) +
            painted("$n", 500f, x = 200f)
        val input = PdfDocumentInput(null, null, "en-US", List(3) { page(it, glyphs(it + 1), body(it + 1)) })
        val book = PdfChapterBuilder.build(input, "كتاب")
        assertEquals(BookLanguage.AR, book.indexed.language)
        assertEquals("الصفحات 1–3", book.indexed.chapters.single().title)
        val blocks = book.blocks.single()
        assertEquals(listOf("الفصل الأول", "${body(1)} ثم نام فيه الجميع؟ الأول؟"), blocks.take(2).map { it.text })
        assertEquals(BlockKind.HEADING, blocks[0].kind)
        assertEquals("no page number is left", 6, blocks.size)
        // The stored text is rebuilt with the stated language: same blocks.
        assertEquals(book.blocks, PdfChapterBuilder.build(input, null, BookLanguage.AR).blocks)
    }

    @Test
    fun onlyArabicIsRecognisedByItsLetters() {
        fun guess(text: String, tag: String? = null) =
            PdfChapterBuilder.arabicByScript(PdfDocumentInput(null, null, tag, listOf(PdfPageText(0, text))))
        assertEquals(BookLanguage.AR, guess("ذهب الولد إلى المدرسة"))
        assertNull("Persian", guess("پسر به مدرسه رفت و گفت چرا"))
        assertNull("Persian by its tag", guess("ذهب الولد إلى المدرسة", "fa-IR"))
        assertNull(guess("The word كتاب means book."))
        assertNull(guess(""))
    }

    /** Every other book reads the page as before, whatever the second reading of it says. */
    @Test
    fun theSecondReadingIsForArabicBooksOnly() {
        val span = PdfTextSpan("ﻡﻼﺳ and more text", 10f, 50f, 80f, 10f, 10f)
        val plain = PdfPageLayout(400f, 600f, listOf(span))
        val both = plain.copy(rtlSpans = RtlPdfText.spans(painted("ﻡﻼﺳ", 50f)))
        assertEquals(PdfLayoutAnalyzer.analyze(listOf(plain)), PdfLayoutAnalyzer.analyze(listOf(both)))
        for (language in BookLanguage.entries - BookLanguage.AR) {
            fun read(layout: PdfPageLayout) = PdfTextCleaner.clean(listOf(PdfPageText(0, "", layout)), language)
            assertEquals("$language", read(plain), read(both))
            assertEquals("$language", "ﻡﻼﺳ and more text", read(both).single().text)
        }
    }
}
