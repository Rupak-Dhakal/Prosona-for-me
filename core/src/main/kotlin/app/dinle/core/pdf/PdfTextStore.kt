package app.dinle.core.pdf

import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.TEXT_PIPELINE_VERSION

/**
 * v1.6 spec §3.4: the cleaned blocks of a PDF book, cached next to it so a chapter load never runs PDFBox. A pure
 * function of the PDF bytes and [TEXT_PIPELINE_VERSION]: never backed up, rebuilt whenever [decode] refuses it.
 *
 * ```
 * prosona-pdf-text 1
 * pipeline 1
 * chapters 2
 * C
 * HEADING\tChapter One
 * PARAGRAPH\tIt was a dark night.
 * C
 * ```
 * Text escapes `\\`, `\n`, `\r` and `\t`, so every block is one line.
 */
object PdfTextStore {
    const val MAGIC: String = "prosona-pdf-text 1"

    fun encode(blocks: List<List<RawBlock>>): String {
        val sb = StringBuilder()
        sb.append(MAGIC).append('\n')
        sb.append("pipeline ").append(TEXT_PIPELINE_VERSION).append('\n')
        sb.append("chapters ").append(blocks.size).append('\n')
        for (chapter in blocks) {
            sb.append("C\n")
            for (b in chapter) sb.append(b.kind.name).append('\t').append(escape(b.text)).append('\n')
        }
        return sb.toString()
    }

    /** Null when [text] is not a store of this format and pipeline version, or is damaged (then rebuild it). */
    fun decode(text: String): List<List<RawBlock>>? {
        val lines = text.split('\n').let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        if (lines.size < 3 || lines[0] != MAGIC) return null
        if (lines[1] != "pipeline $TEXT_PIPELINE_VERSION") return null
        val count = lines[2].removePrefix("chapters ").toIntOrNull()?.takeIf { lines[2].startsWith("chapters ") } ?: return null
        val chapters = ArrayList<MutableList<RawBlock>>(count)
        for (line in lines.subList(3, lines.size)) {
            if (line == "C") {
                chapters.add(ArrayList())
                continue
            }
            val tab = line.indexOf('\t')
            if (tab < 0 || chapters.isEmpty()) return null
            val kind = BlockKind.entries.firstOrNull { it.name == line.substring(0, tab) } ?: return null
            chapters.last().add(RawBlock(kind, unescape(line.substring(tab + 1)) ?: return null))
        }
        return chapters.takeIf { it.size == count }
    }

    private fun escape(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) when (c) {
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> sb.append(c)
        }
        return sb.toString()
    }

    private fun unescape(s: String): String? {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\') {
                sb.append(c)
                i++
                continue
            }
            if (i + 1 >= s.length) return null
            sb.append(
                when (s[i + 1]) {
                    '\\' -> '\\'
                    'n' -> '\n'
                    'r' -> '\r'
                    't' -> '\t'
                    else -> return null
                },
            )
            i += 2
        }
        return sb.toString()
    }
}
