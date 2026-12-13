package app.dinle.core.backup

import app.dinle.core.format.BookFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** v1.6 spec §4.3: PDF book files in `.prosona.zip`, next to EPUBs, without breaking older archives. */
class BackupArchivePdfTest {
    @get:Rule
    val tmp: TemporaryFolder = TemporaryFolder()

    private val manifest = """{"format":"app.prosona.backup"}"""

    /** A zip with a mimetype entry, as an EPUB starts. */
    private val epubBytes: ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("mimetype"))
            z.write("application/epub+zip".toByteArray())
            z.closeEntry()
        }
    }.toByteArray()
    private val pdfBytes: ByteArray = "%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\n%%EOF\n".toByteArray()

    private fun file(name: String, bytes: ByteArray): Pair<String, File> =
        Sha256.hex(bytes) to tmp.newFile(name).apply { writeBytes(bytes) }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { bos ->
        ZipOutputStream(bos).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
        }
    }.toByteArray()

    private fun rejected(bytes: ByteArray): ArchiveRejection {
        try {
            BackupArchiveReader.read(ByteArrayInputStream(bytes), File(tmp.root, "staging"))
        } catch (e: BackupArchiveException) {
            return e.reason
        }
        fail("expected a rejection")
        error("unreachable")
    }

    @Test
    fun `a mixed EPUB and PDF backup round-trips with each file under its own extension`() {
        val epub = file("a.epub", epubBytes)
        // The library stores PDFs as <id>.pdf, but the writer goes by the bytes, so a misnamed file is still right.
        val pdf = file("b.bin", pdfBytes)
        val zip = tmp.newFile("backup.prosona.zip")
        zip.outputStream().use { BackupArchiveWriter.write(it, manifest, listOf(epub, pdf)) }

        ZipFile(zip).use { z ->
            val entries = z.entries().toList()
            assertEquals(listOf("manifest.json", "books/${epub.first}.epub", "books/${pdf.first}.pdf"), entries.map { it.name })
            assertEquals(ZipEntry.STORED, entries[2].method)
        }
        val staging = File(tmp.root, "staging")
        val staged = zip.inputStream().use { BackupArchiveReader.read(it, staging) }
        assertEquals(setOf(epub.first, pdf.first), staged.epubs.keys)
        val stagedPdf = staged.epubs.getValue(pdf.first)
        assertEquals("${pdf.first}.pdf", stagedPdf.name)
        assertEquals("${epub.first}.epub", staged.epubs.getValue(epub.first).name)
        assertArrayEquals(pdfBytes, stagedPdf.readBytes())
        assertEquals(BookFormat.PDF, BookFormat.sniff(stagedPdf))
        assertEquals(staging.canonicalFile, stagedPdf.parentFile.canonicalFile)
    }

    @Test
    fun `an archive without PDFs is laid out exactly as a v1_5 one`() {
        val epub = file("a.epub", epubBytes)
        val legacy = file("legacy.epub", "a pre-1.6 test EPUB of no particular format".toByteArray())
        val zip = tmp.newFile("v16.prosona.zip")
        zip.outputStream().use { BackupArchiveWriter.write(it, manifest, listOf(epub, legacy)) }
        ZipFile(zip).use { z ->
            assertEquals(
                listOf("manifest.json", "books/${epub.first}.epub", "books/${legacy.first}.epub"),
                z.entries().toList().map { it.name },
            )
        }
    }

    @Test
    fun `a Dinle-era or v1_5 archive with only EPUB entries still restores`() {
        val hash = Sha256.hex(epubBytes)
        val legacy = zipOf("manifest.json" to manifest.toByteArray(), "books/$hash.epub" to epubBytes)
        val staged = BackupArchiveReader.read(ByteArrayInputStream(legacy), File(tmp.root, "staging"))
        assertEquals(setOf(hash), staged.epubs.keys)
        assertEquals("$hash.epub", staged.epubs.getValue(hash).name)
    }

    @Test
    fun `PDF entry names are classified strictly`() {
        val hash = "a".repeat(64)
        assertEquals(ArchiveEntry.Pdf(hash), BackupArchiveRules.classify("books/$hash.pdf"))
        assertEquals("books/$hash.pdf", BackupArchiveRules.bookEntryName(hash, BookFormat.PDF))
        assertEquals("books/$hash.epub", BackupArchiveRules.bookEntryName(hash, BookFormat.EPUB))
        assertEquals("books/$hash.epub", BackupArchiveRules.bookEntryName(hash, null))
        for (bad in listOf(
            "books/$hash.PDF", "books/${"A".repeat(64)}.pdf", "books/$hash.pdf/", "books/../$hash.pdf", "/books/$hash.pdf",
            "books/${hash.drop(1)}.pdf", "books/$hash.pdf.zip", "pdfs/$hash.pdf",
        )) {
            assertNull(bad, BackupArchiveRules.classify(bad))
        }
    }

    @Test
    fun `a PDF whose bytes do not match its name is a hash mismatch and leaves nothing staged`() {
        val wrong = "b".repeat(64)
        val bytes = zipOf("manifest.json" to manifest.toByteArray(), "books/$wrong.pdf" to pdfBytes)
        assertEquals(ArchiveRejection.HASH_MISMATCH, rejected(bytes))
        assertFalse(File(tmp.root, "staging/$wrong.pdf").exists())
    }

    @Test
    fun `the same book under both extensions is a duplicate`() {
        val hash = Sha256.hex(pdfBytes)
        val bytes = zipOf(
            "manifest.json" to manifest.toByteArray(),
            "books/$hash.pdf" to pdfBytes,
            "books/$hash.epub" to pdfBytes,
        )
        assertEquals(ArchiveRejection.DUPLICATE_ENTRY, rejected(bytes))
    }

    @Test
    fun `a PDF before the manifest is manifest missing and one over the cap is too large`() {
        val hash = Sha256.hex(pdfBytes)
        assertEquals(ArchiveRejection.MANIFEST_MISSING, rejected(zipOf("books/$hash.pdf" to pdfBytes, "manifest.json" to manifest.toByteArray())))
        val staging = File(tmp.root, "capped")
        try {
            BackupArchiveReader.read(
                ByteArrayInputStream(zipOf("manifest.json" to manifest.toByteArray(), "books/$hash.pdf" to pdfBytes)),
                staging,
                ArchiveLimits(maxEpubBytes = 10),
            )
            fail("expected TOO_LARGE")
        } catch (e: BackupArchiveException) {
            assertEquals(ArchiveRejection.TOO_LARGE, e.reason)
        }
        assertFalse(File(staging, "$hash.pdf").exists())
    }
}
