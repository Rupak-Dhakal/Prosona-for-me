package app.dinle.core.epub

import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TextSegment
import app.dinle.core.text.Segmenter
import app.dinle.core.text.SpeechNormalizer
import java.io.File

/** What indexing an EPUB yields; :app adds the id, cover thumbnail and user overrides to make a `Book`. */
data class IndexedBook(
    val title: String,
    val author: String?,
    val language: BookLanguage?,     // null when dc:language is missing or not a BookLanguage
    val chapters: List<Chapter>,
    val coverHref: String?,          // zip entry path of the cover image
)

object BookIndexer {
    /** [languageOverride]: the reader's own choice; it wins over the file's `dc:language` when the text is read. */
    fun index(file: File, languageOverride: BookLanguage? = null): IndexedBook = EpubArchive(file).use { archive ->
        val opf = OpfParser.parse(archive)
        val textLanguage = languageOverride ?: opf.language
        val toc = TocParser.parse(archive, opf)
        var start = 0
        val chapters = opf.linearSpine.mapIndexed { i, item ->
            val blocks = blocks(archive, item.href, textLanguage)
            // v1.5.3: a heading may hold a <br> ("ACT I\nElsinore"); a title is one line in the contents and top bar.
            val title = toc[item.href]
                ?: blocks.firstOrNull { it.kind == BlockKind.HEADING }?.text?.let(LineBreaks::asSpaces)
                ?: "Chapter ${i + 1}"
            // Blocks are joined with one '\n' each, exactly as in chapterText().
            val count = blocks.sumOf { it.text.length } + (blocks.size - 1).coerceAtLeast(0)
            Chapter(index = i, href = item.href, title = title, charCount = count, startCharInBook = start)
                .also { start += count }
        }
        IndexedBook(
            title = opf.title ?: file.nameWithoutExtension,
            author = opf.author,
            language = opf.language,
            chapters = chapters,
            coverHref = opf.coverHref,
        )
    }

    fun chapterText(file: File, chapter: Chapter, language: BookLanguage): ChapterText =
        EpubArchive(file).use { archive -> assemble(chapter.index, blocks(archive, chapter.href, language), language) }

    /**
     * The play markup of [chapter] (speaker cells, stage directions), keyed to the blocks of [chapterText]; null for a
     * chapter without any. The search first keeps every other book from being parsed a second time.
     */
    fun dramaMarkup(file: File, chapter: Chapter, language: BookLanguage): DramaMarkup? = EpubArchive(file).use { archive ->
        archive.readText(chapter.href)
            ?.takeIf { it.contains(DramaTypes.PERSONA, ignoreCase = true) }
            ?.let { DramaMarkup.of(XhtmlBlockExtractor.extract(it, language)) }
    }

    /**
     * The book's own contents tree (§14.1) over [chapters] (from [index]), with each fragment's `charOffset`
     * filled in. Only chapters that some entry points into with a fragment are read, once each. Empty for no TOC,
     * an unparseable one, or one where nothing maps; never throws. [language] is the book's, as in [chapterText].
     */
    fun toc(file: File, chapters: List<Chapter>, language: BookLanguage? = null): List<TocNode> = try {
        EpubArchive(file).use { archive ->
            val tree = EpubToc.parse(archive, OpfParser.parse(archive), chapters)
            val byIndex = chapters.associateBy { it.index }
            val offsets: Map<Int, Map<String, Int>> = EpubToc.fragmentTargets(tree).keys.associateWith { index ->
                byIndex[index]?.let { chapter ->
                    archive.readText(chapter.href)?.let { XhtmlBlockExtractor.extractWithAnchors(it, language).charOffsets() }
                }.orEmpty()
            }
            EpubToc.withOffsets(tree) { chapterIndex, fragment -> offsets[chapterIndex]?.get(fragment) }
        }
    } catch (e: Exception) {
        emptyList()
    } catch (e: StackOverflowError) {
        // A pathologically nested chapter can overflow the recursive block walk; the contents are optional.
        emptyList()
    }

    /**
     * v1.4.0 polish: the images a cover page at [chapter] could show, best first: the one its own XHTML draws, then
     * the OPF's cover image (EPUB3 `cover-image`, EPUB2 `<meta name="cover">`). Only entries that exist in the zip;
     * empty when there are none or the EPUB cannot be read. Never throws.
     */
    fun coverImageCandidates(file: File, chapter: Chapter): List<String> = try {
        EpubArchive(file).use { archive ->
            val own = archive.readText(chapter.href)?.let { EpubCover.pageImageHref(chapter.href, it) }
            val declared = runCatching { OpfParser.parse(archive).coverHref }.getOrNull()
            listOfNotNull(own, declared).distinct().filter { archive.readBytes(it) != null }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun blocks(archive: EpubArchive, href: String, language: BookLanguage?): List<RawBlock> =
        archive.readText(href)?.let { XhtmlBlockExtractor.extract(it, language) }.orEmpty()

    /** Pure: same blocks + language ⇒ same offsets and segments (§3.1 determinism). */
    fun assemble(chapterIndex: Int, raw: List<RawBlock>, language: BookLanguage): ChapterText {
        val text = StringBuilder()
        val blocks = ArrayList<Block>(raw.size)
        val segments = ArrayList<TextSegment>()
        raw.forEachIndexed { b, rawBlock ->
            if (b > 0) text.append('\n')
            val blockStart = text.length
            text.append(rawBlock.text)
            blocks += Block(index = b, kind = rawBlock.kind, start = blockStart, end = text.length)
            // v1.5.3: sentences and speech come from the text as it read before <br> became '\n' (same length), so
            // segment bounds and speakText are exactly those of v1.5.2 and only the display shows the line breaks.
            val spoken = LineBreaks.asSpaces(rawBlock.text)
            for (span in Segmenter.split(spoken, language)) {
                segments += TextSegment(
                    index = segments.size,
                    blockIndex = b,
                    start = blockStart + span.start,
                    end = blockStart + span.end,
                    speakText = SpeechNormalizer.normalize(spoken.substring(span.start, span.end), language),
                )
            }
        }
        return ChapterText(chapterIndex, text.toString(), blocks, segments)
    }
}
