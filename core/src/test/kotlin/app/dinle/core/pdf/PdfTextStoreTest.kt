package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfTextStoreTest {
    private val blocks = listOf(
        listOf(RawBlock(BlockKind.HEADING, "Chapter One"), RawBlock(BlockKind.PARAGRAPH, "Tabs\tand back\\slashes\nsurvive.")),
        emptyList(),
        listOf(RawBlock(BlockKind.PARAGRAPH, "Şimdi ışıklar yandı. C")),
    )

    @Test
    fun `blocks round-trip, empty chapters included`() {
        assertEquals(blocks, PdfTextStore.decode(PdfTextStore.encode(blocks)))
    }

    @Test
    fun `a store of another format, pipeline or damaged shape is refused`() {
        val good = PdfTextStore.encode(blocks)
        assertNull(PdfTextStore.decode(""))
        assertNull(PdfTextStore.decode(good.replace("prosona-pdf-text 1", "prosona-pdf-text 2")))
        assertNull(PdfTextStore.decode(good.replace("pipeline $TEXT_PIPELINE_VERSION", "pipeline 0")))
        assertNull(PdfTextStore.decode(good.replace("chapters 3", "chapters 4")))
        assertNull(PdfTextStore.decode(good.replace("HEADING\t", "TITLE\t")))
        assertNull(PdfTextStore.decode(good.replace("\\t", "\\q")))
        assertNull(PdfTextStore.decode(good.substringBeforeLast("\nC\n")))
    }

    @Test
    fun `the store is written with the current pipeline version`() {
        assertEquals(2, TEXT_PIPELINE_VERSION)
        assertEquals("pipeline 2", PdfTextStore.encode(blocks).lines()[1])
    }

    /** v1.6.2: a cache written by pipeline 1 (v1.6.0–v1.6.1) is refused, so PdfImporter rebuilds it from the PDF. */
    @Test
    fun `a pipeline 1 store is stale and refused`() {
        val v1 = PdfTextStore.encode(blocks).replace("pipeline $TEXT_PIPELINE_VERSION", "pipeline 1")
        assertNull(PdfTextStore.decode(v1))
    }
}
