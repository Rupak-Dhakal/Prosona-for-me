package app.dinle.core.format

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookFormatTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `magic bytes decide the format`() {
        assertEquals(BookFormat.PDF, BookFormat.sniff("%PDF-1.7\n%âãÏÓ".toByteArray()))
        assertEquals(BookFormat.EPUB, BookFormat.sniff(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)))
        assertNull(BookFormat.sniff("<html>".toByteArray()))
        assertNull(BookFormat.sniff(ByteArray(0)))
        assertNull(BookFormat.sniff("%PD".toByteArray()))
    }

    @Test
    fun `a PDF signature after leading junk within 1 KiB still counts, later it does not`() {
        assertEquals(BookFormat.PDF, BookFormat.sniff(ByteArray(1000) + "%PDF-1.4".toByteArray()))
        assertNull(BookFormat.sniff(ByteArray(1100) + "%PDF-1.4".toByteArray()))
        assertNull(BookFormat.sniff("%PDF-1.4".toByteArray(), length = 3))
    }

    @Test
    fun `a stored file is known by its own extension, else by its bytes`() {
        val pdfBytes = "%PDF-1.7 body".toByteArray()
        assertEquals(BookFormat.PDF, BookFormat.ofStoredFile(tmp.newFile("abc.pdf").apply { writeBytes(pdfBytes) }))
        assertEquals(BookFormat.PDF, BookFormat.ofStoredFile(tmp.newFile("ABC.PDF")))
        assertEquals(BookFormat.EPUB, BookFormat.ofStoredFile(tmp.newFile("abc.epub")))
        assertEquals(BookFormat.PDF, BookFormat.ofStoredFile(tmp.newFile("staged.tmp").apply { writeBytes(pdfBytes) }))
        assertEquals(BookFormat.EPUB, BookFormat.ofStoredFile(tmp.newFile("unknown.tmp").apply { writeBytes(byteArrayOf(1, 2, 3)) }))
        assertEquals(BookFormat.EPUB, BookFormat.ofStoredFile(tmp.root.resolve("missing.bin")))
        assertEquals(BookFormat.PDF, BookFormat.sniff(tmp.newFile("x.bin").apply { writeBytes(pdfBytes) }))
        assertNull(BookFormat.sniff(tmp.root.resolve("absent.bin")))
    }
}
