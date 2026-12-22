package app.dinle.importer

import android.graphics.Bitmap
import android.util.Log
import app.dinle.core.pdf.PdfDocumentInput
import app.dinle.core.pdf.PdfGlyph
import app.dinle.core.pdf.PdfOutlineEntry
import app.dinle.core.pdf.PdfPageLayout
import app.dinle.core.pdf.PdfPageText
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfRejection
import app.dinle.core.pdf.PdfTextSpan
import app.dinle.core.pdf.RtlPdfText
import com.tom_roush.pdfbox.contentstream.operator.markedcontent.BeginMarkedContentSequence
import com.tom_roush.pdfbox.contentstream.operator.markedcontent.BeginMarkedContentSequenceWithProperties
import com.tom_roush.pdfbox.contentstream.operator.markedcontent.EndMarkedContentSequence
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap
import kotlin.math.abs

/**
 * v1.6 spec §4.1: PdfBox-Android behind [PdfDocumentReader]; the only class that imports `com.tom_roush`. Needs
 * `PDFBoxResourceLoader.init` (DinleApp) for its glyph lists and fonts. Every failure of a hostile or broken file maps
 * to a [PdfRejection]; nothing PDFBox throws escapes as anything else.
 */
class PdfBoxDocumentReader : PdfDocumentReader {

    override fun read(file: File): PdfDocumentInput = open(file) { doc ->
        if (doc.isEncrypted) {
            // Opened with the empty user password: an owner-restricted file. Reading aloud is extraction for
            // accessibility, so either permission is enough; with neither the author asked us not to.
            val permission = doc.currentAccessPermission
            if (!permission.canExtractContent() && !permission.canExtractForAccessibility()) {
                throw PdfRejectedException(PdfRejection.ENCRYPTED)
            }
        }
        val info = doc.documentInformation
        PdfDocumentInput(
            title = info?.title,
            author = info?.author,
            languageTag = doc.documentCatalog?.language,
            pages = pages(doc),
            outline = outline(doc),
        )
    }

    override fun renderCover(file: File, target: File, maxPx: Int): Boolean = try {
        open(file) { doc ->
            if (doc.numberOfPages == 0) return@open false
            val box = doc.getPage(0).cropBox
            val longSide = maxOf(box.width, box.height)
            if (longSide <= 0f) return@open false
            // renderImage's scale is relative to 72 dpi, so one point becomes `scale` pixels.
            val bitmap = PDFRenderer(doc).renderImage(0, maxPx / longSide, ImageType.RGB)
            try {
                target.parentFile?.mkdirs()
                target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            } finally {
                bitmap.recycle()
            }
            true
        }
    } catch (e: PdfRejectedException) {
        false
    } catch (e: Exception) {
        Log.w(TAG, "page 1 not rendered; the book gets no thumbnail", e)
        target.delete()
        false
    } catch (e: OutOfMemoryError) {
        // A huge page or image: the cover is optional, the import is not.
        Log.w(TAG, "page 1 too large to render")
        target.delete()
        false
    }

    private inline fun <T> open(file: File, block: (PDDocument) -> T): T {
        val doc = try {
            // Scratch data in a temp file, not the heap: a large scan holds big image streams.
            PDDocument.load(file, MemoryUsageSetting.setupMixed(SCRATCH_MEMORY_BYTES))
        } catch (e: InvalidPasswordException) {
            throw PdfRejectedException(PdfRejection.ENCRYPTED)
        } catch (e: IOException) {
            Log.w(TAG, "not a readable PDF", e)
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        } catch (e: RuntimeException) {
            Log.w(TAG, "PDF parser failed", e)
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        } catch (e: StackOverflowError) {
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        } catch (e: OutOfMemoryError) {
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        }
        return try {
            doc.use(block)
        } catch (e: PdfRejectedException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "PDF content unreadable", e)
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        } catch (e: RuntimeException) {
            Log.w(TAG, "PDF content unreadable", e)
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        } catch (e: StackOverflowError) {
            throw PdfRejectedException(PdfRejection.CORRUPTED)
        }
    }

    private fun pages(doc: PDDocument): List<PdfPageText> {
        val stripper = LayoutStripper().apply {
            setLineSeparator("\n")
            // PDFBox's own paragraph detection (indent, vertical gap) shows up as an empty line for the cleaner.
            setParagraphStart("\n")
            setParagraphEnd("")
            setPageEnd("")
        }
        val rtl = RtlGlyphStripper()
        return (0 until doc.numberOfPages).map { i ->
            stripper.setStartPage(i + 1)
            stripper.setEndPage(i + 1)
            // One broken page (a bad font, a damaged stream) costs its text, not the whole book.
            try {
                val text = stripper.getText(doc)
                val layout = stripper.takeLayout()
                PdfPageText(i, text, if (RtlPdfText.hasRtl(text)) layout.copy(rtlSpans = rtl.read(doc, i)) else layout)
            } catch (e: IOException) {
                Log.w(TAG, "page ${i + 1} text unreadable", e)
                PdfPageText(i, "")
            } catch (e: RuntimeException) {
                Log.w(TAG, "page ${i + 1} text unreadable", e)
                PdfPageText(i, "")
            }
        }
    }

    /** Depth-first, in document order; capped, and safe against outlines whose links loop back. */
    private fun outline(doc: PDDocument): List<PdfOutlineEntry> {
        val root = try {
            doc.documentCatalog?.documentOutline
        } catch (e: RuntimeException) {
            null
        } ?: return emptyList()
        val out = ArrayList<PdfOutlineEntry>()
        val seen = IdentityHashMap<Any, Unit>()
        val pages = doc.pages

        fun walk(node: PDOutlineNode, level: Int) {
            if (level > MAX_OUTLINE_DEPTH) return
            var item: PDOutlineItem? = node.firstChild
            while (item != null && out.size < MAX_OUTLINE_ITEMS) {
                if (seen.put(item.cosObject, Unit) != null) return
                val page = try {
                    item.findDestinationPage(doc)?.let { pages.indexOf(it) } ?: -1
                } catch (e: IOException) {
                    -1
                } catch (e: RuntimeException) {
                    -1
                }
                out += PdfOutlineEntry(item.title.orEmpty(), page, level)
                walk(item, level + 1)
                item = item.nextSibling
            }
        }
        return try {
            walk(root, 0)
            out
        } catch (e: RuntimeException) {
            Log.w(TAG, "outline unreadable; chapters fall back to page chunks", e)
            emptyList()
        } catch (e: StackOverflowError) {
            emptyList()
        }
    }

    /**
     * v1.6.2: the plain stripper, unchanged in its text, that also records each page's glyphs as [PdfTextSpan]s for
     * :core's layout analyzer. Glyphs join a span while they stay on one baseline, in one size and weight, with no gap
     * wider than `max(1.5 × space width, 0.8 × font size)`. Text drawn in another direction than most of the page
     * (a vertical margin stamp) is left out of the layout.
     */
    private class LayoutStripper : PDFTextStripper() {
        private val spans = ArrayList<Run>()
        private val boldFonts = BoldFonts()
        private var pageWidth = 0f
        private var pageHeight = 0f

        // The span being built.
        private val text = StringBuilder()
        private var open = false
        private var x0 = 0f
        private var end = 0f
        private var baseline = 0f
        private var size = 0f
        private var height = 0f
        private var bold = false
        private var dir = 0f
        private var pendingSpace = false

        private class Run(val span: PdfTextSpan, val dir: Float, val letters: Int)

        override fun startPage(page: PDPage?) {
            spans.clear()
            text.setLength(0)
            open = false
            val box = page?.cropBox
            // Positions are read in the upright frame, so a page shown turned by 90° has its sides swapped.
            val turned = page != null && Math.floorMod(page.rotation, 180) == 90
            pageWidth = box?.let { if (turned) it.height else it.width } ?: 0f
            pageHeight = box?.let { if (turned) it.width else it.height } ?: 0f
            super.startPage(page)
        }

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            if (!textPositions.isNullOrEmpty()) record(textPositions)
            super.writeString(text, textPositions)
        }

        /** The spans of the page just read; empty when it had no text. */
        fun takeLayout(): PdfPageLayout {
            flush()
            // The direction most letters are written in; ties go to the first one drawn.
            val letters = LinkedHashMap<Float, Int>()
            for (r in spans) letters[r.dir] = (letters[r.dir] ?: 0) + r.letters
            val main = letters.entries.maxByOrNull { it.value }?.key
            val layout = PdfPageLayout(pageWidth, pageHeight, spans.filter { it.dir == main }.map { it.span })
            spans.clear()
            return layout
        }

        private fun record(positions: List<TextPosition>) {
            // Each writeString call is one word: PDFBox already split the line at its word gaps.
            var wordStart = true
            for (tp in positions) {
                val glyph = tp.unicode ?: continue
                if (glyph.isBlank()) {
                    if (open) pendingSpace = true
                    continue
                }
                val x = tp.xDirAdj
                val y = tp.yDirAdj
                if (!x.isFinite() || !y.isFinite()) continue
                // A glyph with neither a font size nor a height is kept at size 0, never dropped: the layout analyzer
                // reads an unsized span at the body size, so its text still reaches the book.
                val fontSize = tp.fontSizeInPt.takeIf { it.isFinite() && it > 0f }
                    ?: tp.heightDir.takeIf { it.isFinite() && it > 0f }
                    ?: 0f
                val w = tp.widthDirAdj.takeIf { it.isFinite() && it > 0f } ?: 0f
                val h = tp.heightDir.takeIf { it.isFinite() && it > 0f } ?: fontSize
                val glyphBold = boldFonts.isBold(tp.font)
                val glyphDir = tp.dir
                if (open) {
                    val space = tp.widthOfSpace.takeIf { it.isFinite() && it > 0f } ?: 0f
                    val gap = x - end
                    // Size 0 would make every threshold 0 and cut each unsized glyph from the next: such glyphs are
                    // measured by their advance (or the space width) instead. Sized glyphs compare exactly as before.
                    val unsized = maxOf(w, space, MIN_UNSIZED_SCALE)
                    val own = fontSize.takeIf { it > 0f } ?: unsized
                    val pair = maxOf(fontSize, size).takeIf { it > 0f } ?: unsized
                    val split = glyphDir != dir ||
                        abs(y - baseline) > BASELINE_JUMP * pair ||
                        gap > maxOf(1.5f * space, 0.8f * own) ||
                        gap < -0.5f * own ||
                        glyphBold != bold ||
                        // One sized and one unsized glyph always split (any size > 1.15 × 0); two unsized ones never.
                        maxOf(fontSize, size) > SIZE_RATIO * minOf(fontSize, size)
                    if (split) {
                        flush()
                    } else {
                        if ((wordStart || pendingSpace) && text.isNotEmpty() && text.last() != ' ') text.append(' ')
                        text.append(glyph)
                        end = maxOf(end, x + w)
                        height = maxOf(height, h)
                        pendingSpace = false
                        wordStart = false
                        continue
                    }
                }
                text.setLength(0)
                text.append(glyph)
                open = true
                x0 = x
                end = x + w
                baseline = y
                size = fontSize
                height = h
                bold = glyphBold
                dir = glyphDir
                pendingSpace = false
                wordStart = false
            }
        }

        private fun flush() {
            if (!open) return
            val t = text.toString().trim()
            if (t.isNotEmpty()) {
                spans += Run(PdfTextSpan(t, x0, baseline, end - x0, height, size, bold), dir, t.count(Char::isLetter))
            }
            text.setLength(0)
            open = false
            pendingSpace = false
        }
    }

    /**
     * v1.8.0: every glyph of a page with Arabic on it, where it stands, for [RtlPdfText]. PDFBox's own words cannot serve:
     * it does not read `/ActualText`, where Chrome and LibreOffice write the letters of a ligature or of a letter drawn as
     * a body and its dots. The [LayoutStripper] stays as it is, since every other book's offsets were taken in its text.
     */
    private class RtlGlyphStripper : PDFTextStripper() {
        private class Actual(val text: String) {
            val glyphs = ArrayList<PdfGlyph>()
        }

        private val boldFonts = BoldFonts()
        private val glyphs = ArrayList<Pair<Float, PdfGlyph>>()

        /** One entry per open marked-content sequence; a sequence inside one with a text of its own belongs to it. */
        private val open = ArrayList<Actual?>()
        private var page: PDPage? = null

        /** Of the last glyph; a glyph with its text aside takes it over. */
        private var dir = 0f

        init {
            addOperator(BeginMarkedContentSequence())
            addOperator(BeginMarkedContentSequenceWithProperties())
            addOperator(EndMarkedContentSequence())
        }

        fun read(doc: PDDocument, index: Int): List<PdfTextSpan> {
            glyphs.clear()
            open.clear()
            page = doc.getPage(index)
            startPage = index + 1
            endPage = index + 1
            getText(doc)
            // As in the other layout: only the direction most of the page is written in.
            val main = glyphs.groupingBy { it.first }.eachCount().maxByOrNull { it.value }?.key
            return RtlPdfText.spans(glyphs.filter { it.first == main }.map { it.second }).also { glyphs.clear() }
        }

        override fun beginMarkedContentSequence(tag: COSName?, properties: COSDictionary?) {
            val text = properties?.getString(COSName.ACTUAL_TEXT)
            open += open.lastOrNull() ?: text?.let(::Actual)
        }

        override fun endMarkedContentSequence() {
            val actual = open.removeLastOrNull() ?: return
            if (open.lastOrNull() === actual || actual.glyphs.isEmpty()) return
            val widest = actual.glyphs.maxBy { it.width }
            val left = actual.glyphs.minOf { it.x }
            // The text of a whole paragraph has no place on one line: its glyphs then speak for themselves.
            val oneLine = actual.glyphs.all { abs(it.y - widest.y) <= widest.fontSize }
            if (oneLine) {
                val right = actual.glyphs.maxOf { it.x + it.width }
                glyphs += dir to widest.copy(text = actual.text, x = left, width = right - left, actual = true)
            } else {
                actual.glyphs.mapTo(glyphs) { dir to it }
            }
        }

        override fun processTextPosition(text: TextPosition?) {
            val tp = text ?: return
            dir = tp.dir
            add(
                PdfGlyph(
                    text = tp.unicode ?: return,
                    x = tp.xDirAdj,
                    y = tp.yDirAdj,
                    width = tp.widthDirAdj.takeIf { it.isFinite() && it > 0f } ?: 0f,
                    height = tp.heightDir.takeIf { it.isFinite() && it > 0f } ?: 0f,
                    fontSize = tp.fontSizeInPt.takeIf { it.isFinite() && it > 0f } ?: tp.heightDir,
                    isBold = boldFonts.isBold(tp.font),
                ),
            )
        }

        /** PDFBox skips a glyph its font has no letter for; inside an `/ActualText` its place is still wanted. */
        override fun showGlyph(textRenderingMatrix: Matrix, font: PDFont, code: Int, unicode: String?, displacement: Vector) {
            val actual = open.lastOrNull()
            val before = actual?.glyphs?.size
            super.showGlyph(textRenderingMatrix, font, code, unicode, displacement)
            val box = page?.cropBox ?: return
            if (actual == null || actual.glyphs.size != before || page?.rotation != 0) return
            val size = textRenderingMatrix.scalingFactorY
            add(
                PdfGlyph(
                    text = "",
                    x = textRenderingMatrix.translateX - box.lowerLeftX,
                    y = box.height - (textRenderingMatrix.translateY - box.lowerLeftY),
                    width = maxOf(0f, displacement.x * textRenderingMatrix.scalingFactorX),
                    height = size,
                    fontSize = size,
                    isBold = boldFonts.isBold(font),
                ),
            )
        }

        private fun add(glyph: PdfGlyph) {
            val actual = open.lastOrNull()
            if (actual != null) actual.glyphs += glyph else glyphs += dir to glyph
        }
    }

    /** Bold, Black, Heavy, Demibold or Semibold in the font's name, or a bold weight in its descriptor. */
    private class BoldFonts {
        private val known = IdentityHashMap<PDFont, Boolean>()

        fun isBold(font: PDFont?): Boolean {
            if (font == null) return false
            return known.getOrPut(font) {
                try {
                    val descriptor = font.fontDescriptor
                    boldName(font.name) || (descriptor != null &&
                        (descriptor.isForceBold || descriptor.fontWeight >= BOLD_WEIGHT || boldName(descriptor.fontName)))
                } catch (e: RuntimeException) {
                    false
                }
            }
        }

        private fun boldName(name: String?): Boolean {
            val n = name?.lowercase() ?: return false
            return BOLD_WORDS.any { it in n }
        }
    }

    private companion object {
        const val TAG = "PdfBoxDocumentReader"
        const val BASELINE_JUMP = 0.2f
        const val SIZE_RATIO = 1.15f

        /** The least scale (pt) an unsized glyph's thresholds use when it has no advance and no space width either. */
        const val MIN_UNSIZED_SCALE = 1f
        const val BOLD_WEIGHT = 600f
        val BOLD_WORDS = listOf("bold", "black", "heavy", "demibold", "semibold")
        const val JPEG_QUALITY = 85
        const val SCRATCH_MEMORY_BYTES = 16L * 1024 * 1024
        const val MAX_OUTLINE_ITEMS = 4096
        const val MAX_OUTLINE_DEPTH = 16
    }
}
