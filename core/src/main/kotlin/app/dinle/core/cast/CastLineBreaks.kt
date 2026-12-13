package app.dinle.core.cast

import app.dinle.core.model.ChapterText

/**
 * v1.5.3: [ChapterText.text] with each '\n' inside a block (a `<br>`) read as a space, as the text was before. Same
 * length, blocks and segments, so every offset found in it holds in the displayed text. The '\n' between blocks stays.
 */
internal fun ChapterText.withLineBreaksAsSpaces(): ChapterText {
    var chars: CharArray? = null
    for (block in blocks) {
        for (i in block.start until block.end) {
            if (text[i] == '\n') (chars ?: text.toCharArray().also { chars = it })[i] = ' '
        }
    }
    return chars?.let { copy(text = String(it)) } ?: this
}
