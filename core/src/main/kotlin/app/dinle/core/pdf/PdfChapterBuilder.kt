package app.dinle.core.pdf

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.IndexedBook
import app.dinle.core.epub.RawBlock
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.text.TextCleaner
import java.util.Locale

/** A chapter's page range, 0-based and inclusive. */
data class PdfChapterSpan(val title: String, val firstPage: Int, val lastPage: Int, val fromOutline: Boolean)

/**
 * A PDF mapped onto the book contract: [indexed] is what an EPUB's `BookIndexer.index` yields, and [blocks] holds each
 * chapter's reading blocks, the PDF counterpart of an XHTML chapter's `RawBlock`s.
 */
data class PdfBook(val indexed: IndexedBook, val spans: List<PdfChapterSpan>, val blocks: List<List<RawBlock>>) {
    /** Exactly as an EPUB chapter is assembled, so segmentation, normalization and offsets follow the same rules. */
    fun chapterText(chapterIndex: Int, language: BookLanguage): ChapterText =
        BookIndexer.assemble(chapterIndex, blocks.getOrNull(chapterIndex).orEmpty(), language)
}

/** v1.6 spec §3.3: chapters from the outline when it is usable, else fixed 15-page chunks. */
object PdfChapterBuilder {
    const val PAGES_PER_CHUNK: Int = 15

    /** An outline chapter longer than this is split into [PAGES_PER_CHUNK]-page parts. */
    const val MAX_OUTLINE_SPAN_PAGES: Int = 50

    /** Outline levels used: 0 (parts or chapters) and 1 (chapters under parts). */
    const val MAX_OUTLINE_LEVEL: Int = 1

    /** §3.3: a share of Turkish-only letters above this (per mille of letters) marks an untagged book as Turkish. */
    private const val TURKISH_PER_MILLE = 5
    private val turkishOnly = setOf('ı', 'İ', 'ğ', 'Ğ', 'ş', 'Ş')

    /** Persian and Urdu write these on every page; an Arabic book only in a borrowed name. Not `ی` and `ک`: some fonts say so. */
    private const val PERSIAN_URDU = "پچژگٹڈڑے"
    private const val FOREIGN_PER_CENT = 1

    private val producerTitle = Regex(
        "^(?:untitled.*|microsoft (?:word|powerpoint|excel) - .*|.*\\.(?:docx?|pdf|indd|odt|rtf|tex|txt|pages|qxd))$",
        RegexOption.IGNORE_CASE,
    )
    private val fileExtension = Regex("\\.pdf$", RegexOption.IGNORE_CASE)

    /**
     * Cleans [input] and builds its chapters. [fallbackTitle] is the picked file's name when the PDF has no usable
     * title. [languageOverride] is the reader's own choice and wins over the file's. Throws [PdfRejectedException] with
     * [PdfRejection.SCANNED_OR_EMPTY] when there is no text to read.
     */
    fun build(input: PdfDocumentInput, fallbackTitle: String?, languageOverride: BookLanguage? = null): PdfBook {
        val stated = languageOverride ?: arabicByScript(input) ?: BookLanguage.fromTag(input.languageTag)
        val pages = PdfTextCleaner.cleanPages(input.pages, stated)
        if (PdfTextCleaner.isScannedOrEmpty(pages)) throw PdfRejectedException(PdfRejection.SCANNED_OR_EMPTY)
        val language = stated ?: guessLanguage(pages)
        val spans = outlineSpans(input.outline, pages.size, language) ?: chunkSpans(0, pages.size - 1, language)

        var start = 0
        val chapters = ArrayList<Chapter>(spans.size)
        val blocks = ArrayList<List<RawBlock>>(spans.size)
        spans.forEachIndexed { i, span ->
            val raw = PdfTextCleaner.join(pages.subList(span.firstPage, span.lastPage + 1), language)
            val chapterBlocks = if (span.fromOutline) markTitleHeading(raw, span.title) else raw
            // Joined with one '\n' each, exactly as BookIndexer.assemble does.
            val count = chapterBlocks.sumOf { it.text.length } + (chapterBlocks.size - 1).coerceAtLeast(0)
            chapters += Chapter(index = i, href = href(span), title = span.title, charCount = count, startCharInBook = start)
            blocks += chapterBlocks
            start += count
        }
        val indexed = IndexedBook(
            title = usableTitle(input.title, language) ?: fallbackTitle?.let(::cleanFileName)?.takeIf { it.isNotEmpty() } ?: "PDF",
            author = input.author?.let { TextCleaner.clean(it, language) }?.takeIf { it.isNotEmpty() },
            language = language,
            chapters = chapters,
            coverHref = null,
        )
        return PdfBook(indexed, spans, blocks)
    }

    /** Unique per chapter (spans never overlap); not a zip path, so EPUB code that reads hrefs finds nothing. */
    fun href(span: PdfChapterSpan): String = "pdf:pages=${span.firstPage + 1}-${span.lastPage + 1}"

    /**
     * §3.3 outline rule; null when the outline is unusable (fewer than two distinct start pages). Pages before the
     * first entry become a leading chunk-titled chapter; over-long chapters are split.
     */
    internal fun outlineSpans(outline: List<PdfOutlineEntry>, pageCount: Int, language: BookLanguage?): List<PdfChapterSpan>? {
        val entries = outline.asSequence()
            .filter { it.level in 0..MAX_OUTLINE_LEVEL && it.pageIndex in 0 until pageCount }
            .map { it.copy(title = TextCleaner.clean(it.title, language)) }
            .filter { it.title.isNotEmpty() }
            .withIndex()
            // Stable by page; of entries on one page the last in document order (the most specific) wins.
            .sortedWith(compareBy({ it.value.pageIndex }, { it.index }))
            .map { it.value }
            .groupBy { it.pageIndex }
            .map { (_, onPage) -> onPage.last() }
        if (entries.size < 2) return null
        val spans = ArrayList<PdfChapterSpan>()
        if (entries.first().pageIndex > 0) spans += chunkSpans(0, entries.first().pageIndex - 1, language, single = true)
        entries.forEachIndexed { i, e ->
            val last = (entries.getOrNull(i + 1)?.pageIndex ?: pageCount) - 1
            spans += split(PdfChapterSpan(e.title, e.pageIndex, last, fromOutline = true))
        }
        return spans
    }

    private fun split(span: PdfChapterSpan): List<PdfChapterSpan> {
        val length = span.lastPage - span.firstPage + 1
        if (length <= MAX_OUTLINE_SPAN_PAGES) return listOf(span)
        return (span.firstPage..span.lastPage step PAGES_PER_CHUNK).mapIndexed { part, first ->
            val title = if (part == 0) span.title else "${span.title} (${part + 1})"
            PdfChapterSpan(title, first, minOf(first + PAGES_PER_CHUNK - 1, span.lastPage), fromOutline = part == 0)
        }
    }

    /** Fixed chunks over pages [from]..[to]; [single] makes it one span (the front matter before an outline). */
    internal fun chunkSpans(from: Int, to: Int, language: BookLanguage?, single: Boolean = false): List<PdfChapterSpan> {
        if (to < from) return emptyList()
        val step = if (single) to - from + 1 else PAGES_PER_CHUNK
        return (from..to step step).map { first ->
            val last = minOf(first + step - 1, to)
            PdfChapterSpan(chunkTitle(first, last, language), first, last, fromOutline = false)
        }
    }

    /**
     * "Pages 1–15" / "Page 31"; "Sayfa 1–15", "Páginas 1–15", "Seiten 1–15" for a Turkish, Spanish or German book;
     * English when the language is unknown. Machine numbers, so no locale digits.
     */
    fun chunkTitle(firstPage: Int, lastPage: Int, language: BookLanguage?): String {
        val a = firstPage + 1
        val b = lastPage + 1
        val profile = LanguageProfile.of(language ?: BookLanguage.EN)
        return if (a == b) "${profile.pageWord} $a" else "${profile.pagesWord} $a–$b"
    }

    private fun markTitleHeading(blocks: List<RawBlock>, title: String): List<RawBlock> {
        val first = blocks.firstOrNull() ?: return blocks
        if (first.kind == BlockKind.HEADING || canonical(first.text) != canonical(title)) return blocks
        return listOf(first.copy(kind = BlockKind.HEADING)) + blocks.drop(1)
    }

    private fun canonical(text: String): String = text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    internal fun usableTitle(raw: String?, language: BookLanguage? = null): String? {
        val title = raw?.let { TextCleaner.clean(it, language) }?.takeIf { it.isNotEmpty() } ?: return null
        return title.takeUnless { producerTitle.matches(it) }
    }

    private fun cleanFileName(name: String): String = TextCleaner.clean(name.replace(fileExtension, "").replace('_', ' '))

    /**
     * v1.8.0: Arabic when most letters of the file are Arabic's. Asked before the pages are read, because it decides the
     * order they are read in, and even of a file that says "en-US": Word writes its own language there. A Persian or
     * Urdu book, by its tag or by the letters Arabic does not have, stays unknown.
     */
    internal fun arabicByScript(input: PdfDocumentInput): BookLanguage? {
        if (!input.languageTag.isNullOrBlank() && BookLanguage.fromTag(input.languageTag) == null) return null
        var letters = 0L
        var arabic = 0L
        var foreign = 0L
        for (page in input.pages) for (c in page.text) {
            if (!c.isLetter()) continue
            letters++
            if (RtlPdfText.isRtlLetter(c) && c >= '\u0600') arabic++
            if (c in PERSIAN_URDU) foreign++
        }
        return BookLanguage.AR.takeIf { arabic * 2 > letters && foreign * 100 < arabic * FOREIGN_PER_CENT }
    }

    internal fun guessLanguage(pages: List<PdfCleanPage>): BookLanguage? {
        var letters = 0L
        var turkish = 0L
        for (page in pages) for (p in page.paragraphs) for (c in p.text) {
            if (!c.isLetter()) continue
            letters++
            if (c in turkishOnly) turkish++
        }
        return if (letters > 0 && turkish * 1000 >= letters * TURKISH_PER_MILLE) BookLanguage.TR else null
    }
}
