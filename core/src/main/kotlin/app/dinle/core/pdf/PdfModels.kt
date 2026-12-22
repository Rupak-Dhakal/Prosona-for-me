package app.dinle.core.pdf

/**
 * v1.6: what the platform PDF extractor (PdfBox-Android in :app) hands to :core. Pure data, so the cleaning and
 * chapter building that decide every offset are JVM-tested without a PDF library.
 */

/**
 * v1.6.2: one run of text on a page, in PDF points with a top-down y. [x] is the left edge, [y] the baseline, [width]
 * the advance from [x] to the end of the last glyph, [height] the tallest glyph. A run never spans a wide gap or a
 * change of baseline, size or weight, so a line holds one run per cell or column it crosses.
 */
data class PdfTextSpan(
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val fontSize: Float,
    val isBold: Boolean = false,
)

/**
 * v1.6.2: the geometry of one page in reading direction; [spans] in the order the content stream drew them. v1.8.0:
 * [rtlSpans] is a second reading of a page with right-to-left letters ([RtlPdfText.spans]), used for an Arabic book only.
 */
data class PdfPageLayout(
    val width: Float,
    val height: Float,
    val spans: List<PdfTextSpan>,
    val rtlSpans: List<PdfTextSpan>? = null,
)

/**
 * Raw text of one page. Lines are separated by '\n'; an empty line marks a paragraph break the extractor detected.
 * v1.6.2: [layout] is the same text with its geometry; when it holds spans, [PdfLayoutAnalyzer] reads it instead.
 */
data class PdfPageText(val pageIndex: Int, val text: String, val layout: PdfPageLayout? = null)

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
