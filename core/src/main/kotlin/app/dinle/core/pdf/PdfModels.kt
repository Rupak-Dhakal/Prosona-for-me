package app.dinle.core.pdf

/**
 * v1.6: what the platform PDF extractor (PdfBox-Android in :app) hands to :core. Pure data, so the cleaning and
 * chapter building that decide every offset are JVM-tested without a PDF library.
 */

/** Raw text of one page. Lines are separated by '\n'; an empty line marks a paragraph break the extractor detected. */
data class PdfPageText(val pageIndex: Int, val text: String)

/** One outline (bookmark) entry, flattened in document order. [pageIndex] is -1 when the target cannot be resolved. */
data class PdfOutlineEntry(val title: String, val pageIndex: Int, val level: Int)

data class PdfDocumentInput(
    val title: String?,
    val author: String?,
    /** The catalog's /Lang, e.g. "tr-TR"; null when absent. */
    val languageTag: String?,
    val pages: List<PdfPageText>,
    val outline: List<PdfOutlineEntry> = emptyList(),
) {
    val pageCount: Int get() = pages.size
}

/** Why a PDF cannot become a book. Each has its own EN/TR message in :app. */
enum class PdfRejection {
    /** Needs a password, or forbids text extraction (even for accessibility). */
    ENCRYPTED,

    /** Not parseable as a PDF. */
    CORRUPTED,

    /** No usable text layer: a scan or image-only document (v1.6 has no OCR), or no text at all. */
    SCANNED_OR_EMPTY,
}

class PdfRejectedException(val reason: PdfRejection, message: String = reason.name) : Exception(message)
