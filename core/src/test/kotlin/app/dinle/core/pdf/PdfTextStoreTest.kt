package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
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
        assertNull(PdfTextStore.decode(good.replace("pipeline 1", "pipeline 0")))
        assertNull(PdfTextStore.decode(good.replace("chapters 3", "chapters 4")))
        assertNull(PdfTextStore.decode(good.replace("HEADING\t", "TITLE\t")))
        assertNull(PdfTextStore.decode(good.replace("\\t", "\\q")))
        assertNull(PdfTextStore.decode(good.substringBeforeLast("\nC\n")))
    }
}
