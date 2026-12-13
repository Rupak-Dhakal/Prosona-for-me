package app.dinle.core.format

import java.io.File

/**
 * v1.6: the two book file formats. A file from outside (a SAF pick, a staged backup entry) is routed by its first
 * bytes, never by its name or MIME type; a file we stored ourselves is named `<id>.epub` or `<id>.pdf`.
 */
enum class BookFormat(val extension: String) {
    EPUB("epub"),
    PDF("pdf");

    companion object {
        /** Bytes [sniff] looks at: the PDF spec lets `%PDF-` follow up to 1024 bytes of leading junk. */
        const val HEADER_BYTES: Int = 1024

        private val PDF_MAGIC: ByteArray = "%PDF-".toByteArray(Charsets.US_ASCII)
        private val ZIP_MAGIC: ByteArray = byteArrayOf(0x50, 0x4B, 0x03, 0x04)

        /** PDF, EPUB (any zip: the indexer judges the rest) or null for anything else; looks at [length] bytes. */
        fun sniff(header: ByteArray, length: Int = header.size): BookFormat? {
            val n = minOf(length, header.size, HEADER_BYTES)
            if (startsWith(header, n, 0, ZIP_MAGIC)) return EPUB
            for (at in 0..n - PDF_MAGIC.size) {
                if (startsWith(header, n, at, PDF_MAGIC)) return PDF
            }
            return null
        }

        /** [sniff] on the first [HEADER_BYTES] of [file]; null when it cannot be read. */
        fun sniff(file: File): BookFormat? = try {
            file.inputStream().use { input ->
                val buf = ByteArray(HEADER_BYTES)
                var read = 0
                while (read < buf.size) {
                    val n = input.read(buf, read, buf.size - read)
                    if (n < 0) break
                    read += n
                }
                sniff(buf, read)
            }
        } catch (e: java.io.IOException) {
            null
        } catch (e: SecurityException) {
            null
        }

        /**
         * The format of a book file the app stored itself (`files/books/<id>.<ext>`): its extension, else its bytes,
         * else EPUB (every pre-1.6 book is one). Lowercase-invariant, so Turkish-I never applies.
         */
        fun ofStoredFile(file: File): BookFormat = when (file.extension.lowercase()) {
            PDF.extension -> PDF
            EPUB.extension -> EPUB
            else -> sniff(file) ?: EPUB
        }

        private fun startsWith(bytes: ByteArray, length: Int, at: Int, magic: ByteArray): Boolean {
            if (at + magic.size > length) return false
            for (i in magic.indices) if (bytes[at + i] != magic[i]) return false
            return true
        }
    }
}
