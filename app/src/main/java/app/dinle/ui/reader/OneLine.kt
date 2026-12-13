package app.dinle.ui.reader

/**
 * v1.5.3: a sentence's text for a short preview (`maxLines` 1–2). Its '\n' are `<br>` line breaks (cast lists, verse),
 * which there would leave a half-empty first line; each reads as the space it was before v1.5.3 (same length).
 */
internal fun oneLine(text: String): String = text.replace('\n', ' ')
