package app.dinle.core.model

import java.util.Locale

/** Bump when cleaner/extractor/segmenter output can shift offsets. Stored per book; mismatch ⇒ re-index (see §3.1). */
const val TEXT_PIPELINE_VERSION: Int = 2

/** Engine-independent segment bounds, in display chars. Identical segments for every engine ⇒ hot-switch keeps the index. */
const val MAX_SEGMENT_CHARS: Int = 240
const val MIN_SEGMENT_CHARS: Int = 12

/** First 16 lowercase hex chars of SHA-256 over the EPUB file bytes (dedupe + stable id). */
@JvmInline
value class BookId(val value: String)

enum class BookLanguage(val tag: String) {
    EN("en"),
    TR("tr"),
    ES("es"),
    DE("de"),
    FR("fr"),
    PT("pt"),
    ID("id"),
    VI("vi"),
    SV("sv"),
    DA("da"),
    FI("fi"),
    IT("it"),
    NL("nl"),
    PL("pl"),
    CS("cs"),
    HU("hu"),
    HR("hr"),
    RO("ro"),
    UK("uk"),
    RU("ru"),
    HI("hi"),
    AR("ar");

    /** Use for every case conversion / lookup on book text. Never rely on Locale.getDefault(). */
    val locale: Locale get() = Locale.forLanguageTag(tag)

    companion object {
        /** ISO 639-2 codes, which some EPUBs use; where a language has two (B and T), both. */
        private val ISO_639_2: Map<String, BookLanguage> = mapOf(
            "eng" to EN, "tur" to TR, "spa" to ES, "ger" to DE, "deu" to DE, "fre" to FR, "fra" to FR, "por" to PT,
            "ind" to ID, "vie" to VI, "swe" to SV, "dan" to DA, "fin" to FI, "ita" to IT, "dut" to NL, "nld" to NL,
            "pol" to PL, "cze" to CS, "ces" to CS, "hun" to HU, "hrv" to HR, "rum" to RO, "ron" to RO,
            "ukr" to UK, "rus" to RU, "hin" to HI, "ara" to AR,
        )

        fun fromTag(tag: String?): BookLanguage? {
            val t = tag?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
            return entries.firstOrNull { it.tag == t } ?: ISO_639_2[t]
        }
    }
}

data class Book(
    val id: BookId,
    val title: String,
    val author: String?,
    val language: BookLanguage,      // dc:language, user-overridable per book
    val chapters: List<Chapter>,     // linear spine items only, spine order
    val coverPath: String?,          // app-private JPEG thumbnail
    val textVersion: Int,            // TEXT_PIPELINE_VERSION at index time
) {
    val totalChars: Int get() = chapters.sumOf { it.charCount }
}

/** One linear spine item. [index] = position among linear spine items. */
data class Chapter(
    val index: Int,
    val href: String,                // zip entry path of the XHTML
    val title: String,               // nav/NCX title, else first heading, else "Chapter n"
    val charCount: Int,              // == ChapterText.text.length
    val startCharInBook: Int,        // prefix sum, for progress %
)

enum class BlockKind { HEADING, PARAGRAPH, QUOTE, LIST_ITEM, PREFORMATTED }

/** [start, end) into ChapterText.text. Consecutive blocks are separated by exactly one '\n'. */
data class Block(val index: Int, val kind: BlockKind, val start: Int, val end: Int)

/** Smallest unit of speech AND highlight. Never crosses a block. Engine-independent. */
data class TextSegment(
    val index: Int,                  // 0-based within chapter
    val blockIndex: Int,
    val start: Int,                  // [start, end) into ChapterText.text (display offsets)
    val end: Int,
    val speakText: String,           // language-normalized speech text (§3.2), engine-agnostic
)

/** Pure function of (EPUB bytes, chapterIndex, TEXT_PIPELINE_VERSION). Derived on demand, never persisted. */
data class ChapterText(
    val chapterIndex: Int,
    val text: String,
    val blocks: List<Block>,
    val segments: List<TextSegment>,
) {
    /** Segment containing [charOffset], else the first segment after it, else the last; -1 if no segments. */
    fun segmentIndexAt(charOffset: Int): Int {
        if (segments.isEmpty()) return -1
        var lo = 0
        var hi = segments.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (segments[mid].end <= charOffset) lo = mid + 1 else hi = mid
        }
        return lo
    }
}

data class SegmentRef(val chapterIndex: Int, val segmentIndex: Int)

enum class PositionSource { TTS, MANUAL, JUMP }

/**
 * The one persisted position per book. Anchored by char offset (robust to re-segmentation).
 * Segment index is always derived via ChapterText.segmentIndexAt, never stored.
 */
data class ReadingPosition(
    val bookId: BookId,
    val chapterIndex: Int,
    val charOffset: Int,             // start offset of the anchored segment when written
    val source: PositionSource,
    val updatedAtMillis: Long,
)
