package app.dinle.core.epub

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.TextCleaner

/**
 * v1.5.3: explicit `<br>` line breaks inside one block (cast lists, speaker cues, verse). Each `<br>` stood for one
 * space up to v1.5.2, and stored offsets (positions, bookmarks, quotes, TOC fragments, speaker spans) were taken in that
 * text. So a block keeps exactly that text, char for char, except that the spaces which stood for a `<br>` read '\n':
 * the same length, the same offsets, and `TEXT_PIPELINE_VERSION` stays as it is.
 */
internal object LineBreaks {
    /**
     * [raw] is a block's inline text with one ' ' at each index in [breaks] (its `<br>` elements, ascending). Each line
     * between breaks is cleaned on its own, empty lines are dropped (so leading, trailing and repeated `<br>` vanish),
     * and the rest are joined with '\n'. Should that ever differ from the v1.5.2 text by more than '\n' for ' ' (a
     * whitespace char [TextCleaner] keeps but a line trim drops), the v1.5.2 text wins: offsets never move.
     */
    fun clean(raw: String, breaks: List<Int>, language: BookLanguage? = null): String {
        val flat = TextCleaner.clean(raw, language)
        if (breaks.isEmpty() || flat.isEmpty()) return flat
        val lines = ArrayList<String>(breaks.size + 1)
        var from = 0
        for (at in breaks) {
            lines += TextCleaner.clean(raw.substring(from, at), language)
            from = at + 1 // past the ' ' that stands for the <br>
        }
        lines += TextCleaner.clean(raw.substring(from), language)
        val joined = lines.filter { it.isNotEmpty() }.joinToString("\n")
        return if (asSpaces(joined) == flat) joined else flat
    }

    /** The text as it read before v1.5.3: each line break a space. Same length, same offsets. */
    fun asSpaces(text: String): String = text.replace('\n', ' ')
}
