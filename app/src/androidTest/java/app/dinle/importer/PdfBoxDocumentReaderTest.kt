package app.dinle.importer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.dinle.core.pdf.PdfChapterBuilder
import app.dinle.core.pdf.PdfRejectedException
import app.dinle.core.pdf.PdfRejection
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * v1.6 spec §4.1, NEEDS-DEVICE: the real PdfBox-Android against PDFs it writes itself (text, outline, encryption,
 * image-only), so no binary fixture lives in the repo.
 */
@RunWith(AndroidJUnit4::class)
class PdfBoxDocumentReaderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "pdf-reader-test")
    private val reader = PdfBoxDocumentReader()

    @Before
    fun setUp() {
        PDFBoxResourceLoader.init(context)
        dir.deleteRecursively()
        dir.mkdirs()
    }

    private fun write(name: String, pages: List<List<String>>, outline: Boolean = false, protect: StandardProtectionPolicy? = null): File {
        val file = File(dir, name)
        PDDocument().use { doc ->
            doc.documentInformation.title = "Generated Book"
            for (lines in pages) {
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { content ->
                    if (lines.isNotEmpty()) {
                        content.beginText()
                        content.setFont(PDType1Font.HELVETICA, 12f)
                        content.newLineAtOffset(72f, 720f)
                        for (line in lines) {
                            content.showText(line)
                            content.newLineAtOffset(0f, -16f)
                        }
                        content.endText()
                    }
                }
            }
            if (outline) {
                val root = PDDocumentOutline()
                doc.documentCatalog.documentOutline = root
                listOf("Opening" to 0, "Closing" to 1).forEach { (title, index) ->
                    root.addLast(PDOutlineItem().apply { this.title = title; setDestination(doc.getPage(index)) })
                }
            }
            protect?.let(doc::protect)
            doc.save(file)
        }
        return file
    }

    private val prose = listOf(
        "The lighthouse keeper climbed the stairs every evening at the same",
        "hour, and every evening the lamp was lit before the sun had set.",
    )

    @Test
    fun textPagesOutlineAndMetadataAreRead() {
        val file = write("book.pdf", listOf(prose, prose), outline = true)
        val input = reader.read(file)
        assertEquals("Generated Book", input.title)
        assertEquals(2, input.pageCount)
        assertTrue(input.pages[0].text, input.pages[0].text.contains("lighthouse keeper"))
        assertEquals(listOf("Opening" to 0, "Closing" to 1), input.outline.map { it.title to it.pageIndex })
        val book = PdfChapterBuilder.build(input, null)
        assertEquals(listOf("Opening", "Closing"), book.indexed.chapters.map { it.title })
        assertTrue(book.blocks[0].single().text.contains("same hour, and every evening"))
    }

    @Test
    fun aPasswordProtectedPdfIsEncrypted() {
        val file = write("locked.pdf", listOf(prose), protect = StandardProtectionPolicy("owner", "user", AccessPermission()))
        expect(PdfRejection.ENCRYPTED) { reader.read(file) }
    }

    @Test
    fun anOwnerRestrictedPdfThatForbidsExtractionIsEncrypted() {
        val none = AccessPermission().apply {
            setCanExtractContent(false)
            setCanExtractForAccessibility(false)
        }
        val file = write("restricted.pdf", listOf(prose), protect = StandardProtectionPolicy("owner", "", none))
        expect(PdfRejection.ENCRYPTED) { reader.read(file) }
    }

    @Test
    fun anOwnerRestrictedPdfThatAllowsAccessibilityIsRead() {
        val accessible = AccessPermission().apply {
            setCanExtractContent(false)
            setCanExtractForAccessibility(true)
        }
        val file = write("accessible.pdf", listOf(prose), protect = StandardProtectionPolicy("owner", "", accessible))
        assertTrue(reader.read(file).pages.single().text.contains("lighthouse"))
    }

    @Test
    fun garbageIsCorrupted() {
        val file = File(dir, "garbage.pdf").apply { writeBytes("%PDF-1.7\nnot really a pdf".toByteArray()) }
        expect(PdfRejection.CORRUPTED) { reader.read(file) }
    }

    @Test
    fun anImageOnlyPdfIsScannedOrEmpty() {
        val file = write("blank.pdf", List(5) { emptyList() })
        expect(PdfRejection.SCANNED_OR_EMPTY) { PdfChapterBuilder.build(reader.read(file), null) }
    }

    @Test
    fun pageOneRendersAsAThumbnail() {
        val file = write("cover.pdf", listOf(prose))
        val target = File(dir, "cover.jpg")
        assertTrue(reader.renderCover(file, target, 400))
        assertTrue(target.length() > 0)
    }

    private fun expect(reason: PdfRejection, block: () -> Unit) {
        try {
            block()
            fail("expected $reason")
        } catch (e: PdfRejectedException) {
            assertEquals(reason, e.reason)
        }
    }
}
