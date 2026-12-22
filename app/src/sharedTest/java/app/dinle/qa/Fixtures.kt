package app.dinle.qa

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Books written on the spot, so no binary fixture lives in the repository. */
internal object Fixtures {
    /** One chapter; a run-time [title] keeps the file's hash unlike any book already in the library. */
    fun epub(title: String, language: String, paragraphs: List<String>): ByteArray {
        val entries = linkedMapOf(
            "META-INF/container.xml" to """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="b.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "b.opf" to """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" unique-identifier="u" version="2.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>$title</dc:title><dc:language>$language</dc:language></metadata><manifest><item id="c" href="c.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c"/></spine></package>""",
            "c.xhtml" to """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>c</title></head><body>${paragraphs.joinToString("") { "<p>$it</p>" }}</body></html>""",
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val mimetype = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            })
            zip.write(mimetype)
            for ((path, content) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
            }
        }
        return out.toByteArray()
    }

    /** A line of a page: [x] is its left edge, or its right edge when it is Arabic. */
    class Line(val text: String, val x: Float, val y: Float)

    /** Glyphs drawn in place of the letters they stand for, each with its `/ActualText`, as Chrome and LibreOffice do. */
    class Stand(val letters: String, val glyph: String)

    /** [naskh] null: a Latin page in Helvetica. Arabic is painted from the left, its last letter first, as a word processor leaves it. */
    fun pdf(title: String, lines: List<Line>, naskh: File? = null, stands: List<Stand> = emptyList(), size: Float = 14f): ByteArray {
        val out = ByteArrayOutputStream()
        PDDocument().use { doc ->
            doc.documentInformation.title = title
            val font: PDFont = naskh?.let { PDType0Font.load(doc, it) } ?: PDType1Font.HELVETICA
            val page = PDPage()
            doc.addPage(page)
            PDPageContentStream(doc, page).use { content ->
                for (line in lines) {
                    val runs = runs(line.text, stands).let { runs -> if (naskh != null) runs.reversed().map { it.copy(shown = visual(it.shown)) } else runs }
                    val width = runs.sumOf { font.getStringWidth(it.shown).toDouble() }.toFloat() / 1000f * size
                    content.beginText()
                    content.setFont(font, size)
                    content.newLineAtOffset(if (naskh != null) line.x - width else line.x, line.y)
                    for (run in runs) {
                        if (run.actual != null) {
                            // Written into the operator itself, the way both do it; PDFBox's own call files it as a resource.
                            val hex = run.actual.toByteArray(Charsets.UTF_16BE).joinToString("") { "%02X".format(Locale.ROOT, it) }
                            @Suppress("DEPRECATION")
                            content.appendRawCommands("/Span <</ActualText <FEFF$hex>>> BDC\n")
                        }
                        content.showText(run.shown)
                        if (run.actual != null) content.endMarkedContent()
                    }
                    content.endText()
                }
            }
            doc.save(out)
        }
        return out.toByteArray()
    }

    /** Letters as the shaped glyphs older exporters write (U+FE80 to U+FEFC), lam-alef as one glyph. */
    fun presentationForms(text: String): String = buildString {
        var joined = false
        var i = 0
        while (i < text.length) {
            val ligature = if (i + 1 < text.length) FORMS[text.substring(i, i + 2)] else null
            val letter = ligature ?: FORMS[text[i].toString()]
            val next = i + if (ligature != null) 2 else 1
            if (letter == null) {
                append(text[i])
                joined = false
            } else {
                // Forms stand in Unicode's order: isolated, final, initial, medial. Two forms: it never joins the next letter.
                val joinsNext = letter.size == 4 && next < text.length && (FORMS[text[next].toString()]?.size ?: 0) >= 2
                val form = (if (joined && letter.size > 1) 1 else 0) + if (joinsNext) 2 else 0
                append(letter[form])
                joined = joinsNext
            }
            i = next
        }
    }

    /** What each letter, or lam with alef, is drawn as; read off Unicode's own compatibility mappings. */
    private val FORMS: Map<String, List<Char>> =
        ('\uFE80'..'\uFEFC').groupBy { Normalizer.normalize(it.toString(), Normalizer.Form.NFKC) }

    fun canDraw(naskh: File, text: String): Boolean = PDDocument().use { doc ->
        val font = PDType0Font.load(doc, naskh)
        try {
            font.encode(text).isNotEmpty()
        } catch (e: IllegalArgumentException) {
            // PDFBox's answer for a letter the font has no glyph for.
            false
        }
    }

    private data class Run(val shown: String, val actual: String?)

    private fun runs(text: String, stands: List<Stand>): List<Run> {
        val out = ArrayList<Run>()
        var from = 0
        while (from < text.length) {
            val next = stands.mapNotNull { s -> text.indexOf(s.letters, from).takeIf { it >= 0 }?.let { it to s } }.minByOrNull { it.first }
            val at = next?.first ?: text.length
            if (at > from) out += Run(text.substring(from, at), null)
            if (next == null) break
            out += Run(next.second.glyph, next.second.letters)
            from = at + next.second.letters.length
        }
        return out
    }

    /** Right to left, with numbers as they stand and brackets facing their words. */
    private fun visual(text: String): String {
        val turned = text.reversed().map { c -> "()«»".indexOf(c).let { if (it < 0) c else "()«»"[it xor 1] } }.joinToString("")
        return Regex("[0-9٠-٩]+").replace(turned) { it.value.reversed() }
    }
}
