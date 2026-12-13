package app.dinle.ui.common

import androidx.annotation.StringRes
import app.dinle.R
import app.dinle.core.pdf.PdfRejection

/**
 * v1.6 spec §4.2: what the import pickers offer. The bytes decide the format afterwards, never the MIME type, so
 * "*" + "/" + "*" stays for providers that label EPUBs (and some PDFs) as octet-stream.
 */
val BOOK_IMPORT_TYPES: Array<String> = arrayOf("application/epub+zip", "application/pdf", "*/*")

/** A pending book is linked to its own file, EPUB or PDF; its hash decides which. */
val BOOK_LINK_TYPES: Array<String> = arrayOf("application/epub+zip", "application/pdf")

/** v1.6 spec §4.4: the snackbar text for a PDF that cannot become a book. */
@StringRes
fun PdfRejection.messageRes(): Int = when (this) {
    PdfRejection.ENCRYPTED -> R.string.library_pdf_encrypted
    PdfRejection.CORRUPTED -> R.string.library_pdf_corrupted
    PdfRejection.SCANNED_OR_EMPTY -> R.string.library_pdf_scanned
}
