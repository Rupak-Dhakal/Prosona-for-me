package app.dinle.core.epub

import org.jsoup.nodes.Element

/**
 * What a play's semantic markup (`epub:type`, as in Standard Ebooks) says about its chapter, for the cast analyzer.
 * It travels beside `ChapterText`, never in it: the display text, sentences and offsets of the book stay what they
 * were, so a book imported earlier needs no re-index. [blocks] is keyed by block index.
 */
class DramaMarkup private constructor(val blocks: Map<Int, BlockDrama>) {
    companion object {
        /** Null when no speaker cell was found: the chapter is then read by its text alone, as before. */
        internal fun of(raw: List<RawBlock>): DramaMarkup? {
            if (raw.none { it.drama?.cue != null }) return null
            return DramaMarkup(raw.withIndex().mapNotNull { (i, block) -> block.drama?.let { i to it } }.toMap())
        }
    }
}

/**
 * One block's part in a play; every range is relative to the block's text. [inPlayTable]: the block stands in a table
 * with speaker cells, so its text outside [cue] and [directions] is speech, from [speechStart] on.
 */
data class BlockDrama(
    val cue: SpeakerCell? = null,
    val directions: List<IntRange> = emptyList(),
    val speechStart: Int = 0,
    val inPlayTable: Boolean = false,
)

/** A speaker cell's text at [range]. [names] has one entry per speaker: "Marcellus<br/>Bernardo" speak together. */
data class SpeakerCell(val range: IntRange, val names: List<String>)

/** Reads the drama vocabulary off elements. */
internal object DramaTypes {
    const val PERSONA = "z3998:persona"
    private const val STAGE_DIRECTION = "z3998:stage-direction"
    private const val DRAMATIS_PERSONAE = "z3998:dramatis-personae"
    private val cells = setOf("td", "th")
    private val nameSeparator = Regex("\\n|\\s*[,&/]\\s*|\\s+and\\s+")
    private val bracketed = Regex("\\([^)]*\\)|\\[[^\\]]*]")

    fun isDirection(el: Element): Boolean = STAGE_DIRECTION in el.types()

    /** A name inside a stage direction or a sentence is marked as a persona too; only a whole table cell is a speaker. */
    fun isSpeakerCell(el: Element): Boolean {
        if (el.localName.lowercase() !in cells) return false
        val types = el.types()
        return PERSONA in types && STAGE_DIRECTION !in types && el.parents().none { DRAMATIS_PERSONAE in it.types() }
    }

    fun isPlayTable(el: Element): Boolean = el.isNamed("table") && el.getAllElements().any(::isSpeakerCell)

    /** The speaker(s) named by a cell's cleaned [text], its [directions] left out; null when it names nobody. */
    fun speakerCell(text: String, directions: List<IntRange>): SpeakerCell? {
        val range = outside(directions, 0, text.length).firstOrNull { r -> r.any { text[it].isLetterOrDigit() } } ?: return null
        val names = text.substring(range).replace(bracketed, " ").split(nameSeparator)
            .map { name -> name.trim { it.isWhitespace() || it in ".,:;—–-" } }
            .filter { name -> name.any(Char::isLetterOrDigit) }
        return if (names.isEmpty()) null else SpeakerCell(range, names)
    }

    /** [from, to) minus [cuts]. */
    fun outside(cuts: List<IntRange>, from: Int, to: Int): List<IntRange> {
        val out = ArrayList<IntRange>()
        var at = from
        for (cut in cuts.sortedBy { it.first }) {
            if (cut.first > at) out += at until minOf(cut.first, to)
            at = maxOf(at, cut.last + 1)
        }
        if (at < to) out += at until to
        return out.filter { !it.isEmpty() }
    }

    /** `epub:type` tokens under whatever prefix the file binds to the EPUB namespace (`ops:type`), lowercased. */
    private fun Element.types(): Set<String> {
        if (attributesSize() == 0) return emptySet()
        return attributes().filter { ':' in it.key && it.key.substringAfterLast(':').equals("type", ignoreCase = true) }
            .flatMapTo(LinkedHashSet()) { tokens(it.value.lowercase()) }
    }
}
