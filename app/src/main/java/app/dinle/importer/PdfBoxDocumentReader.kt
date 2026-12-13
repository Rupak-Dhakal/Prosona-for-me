package app.dinle.importer

import android.graphics.Bitmap
import android.util.Log
import app.dinle.core.pdf.PdfDocumentInput
import app.dinle.core.pdf.PdfOutlineEntry
import app.dinle.core.pdf.PdfPageText
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfRejection
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap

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
        val stripper = PDFTextStripper().apply {
            setLineSeparator("\n")
            // PDFBox's own paragraph detection (indent, vertical gap) shows up as an empty line for the cleaner.
            setParagraphStart("\n")
            setParagraphEnd("")
            setPageEnd("")
        }
        return (0 until doc.numberOfPages).map { i ->
            stripper.setStartPage(i + 1)
            stripper.setEndPage(i + 1)
            // One broken page (a bad font, a damaged stream) costs its text, not the whole book.
            val text = try {
                stripper.getText(doc)
            } catch (e: IOException) {
                Log.w(TAG, "page ${i + 1} text unreadable", e)
                ""
            } catch (e: RuntimeException) {
                Log.w(TAG, "page ${i + 1} text unreadable", e)
                ""
            }
            PdfPageText(i, text)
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

    private companion object {
        const val TAG = "PdfBoxDocumentReader"
        const val JPEG_QUALITY = 85
        const val SCRATCH_MEMORY_BYTES = 16L * 1024 * 1024
        const val MAX_OUTLINE_ITEMS = 4096
        const val MAX_OUTLINE_DEPTH = 16
    }
}
