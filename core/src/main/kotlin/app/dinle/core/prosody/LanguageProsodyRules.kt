package app.dinle.core.prosody

import app.dinle.core.model.BookLanguage

/** The punctuation that ends a segment once closing quotes and brackets are skipped. */
enum class TrailingMark { ELLIPSIS, PAUSE_DASH, QUESTION_OR_EXCLAMATION, PERIOD, NONE }

/**
 * Language-aware punctuation reading for [ProsodyPlanner] (§5.2). Speaker-independent: it sees quote marks and
 * dashes, never who speaks. A new language (DE, ES, SV, JA) is one more instance with its own endings and marks.
 */
class LanguageProsodyRules private constructor(
    private val ellipsisEndings: List<String>,
) {
    fun trailingMark(displayText: String): TrailingMark {
        val core = displayText.trimEnd { it.isWhitespace() || it in CLOSERS }
        if (ellipsisEndings.any { core.endsWith(it) }) return TrailingMark.ELLIPSIS
        return when (core.lastOrNull()) {
            null -> TrailingMark.NONE
            in DASHES -> if (closesAside(core)) TrailingMark.NONE else TrailingMark.PAUSE_DASH
            '?', '!' -> TrailingMark.QUESTION_OR_EXCLAMATION
            '.' -> TrailingMark.PERIOD
            else -> TrailingMark.NONE
        }
    }

    /** The segment ends on a quote mark, so speech hands over to narration (or the reverse). */
    fun closesDialogue(displayText: String): Boolean = displayText.trimEnd().lastOrNull()?.let { it in QUOTES } == true

    /** The next segment opens with a quote mark or a dialogue dash. */
    fun opensDialogue(nextDisplayText: String?): Boolean =
        nextDisplayText?.trimStart()?.firstOrNull()?.let { it in QUOTES || it in DASHES } == true

    /**
     * "Ali — o yorgun adam —": the trailing dash closes an aside, which reads as a comma, not a pause. An odd number
     * of dashes before it means one is still open; a leading dialogue dash ("— Ama ben —") opens the line, not an aside.
     */
    private fun closesAside(core: String): Boolean {
        val body = core.dropLast(1)
        var from = body.indexOfFirst { !it.isWhitespace() && it !in OPENERS }
        if (from < 0) return false
        if (body[from] in DASHES) from++
        return body.substring(from).count { it in DASHES } % 2 == 1
    }

    companion object {
        private const val DASHES = "—–"
        private const val QUOTES = "\"“”«»"
        private const val OPENERS = "\"“«‘'(["
        private const val CLOSERS = "\"”’'»›)]}"

        private val EN = LanguageProsodyRules(ellipsisEndings = listOf("...", "…"))

        // TDK writes a trailing-off question or exclamation as "?.." / "!..", two dots after the mark.
        private val TR = LanguageProsodyRules(ellipsisEndings = listOf("...", "…", "?..", "!.."))

        fun of(language: BookLanguage): LanguageProsodyRules = when (language) {
            BookLanguage.EN -> EN
            BookLanguage.TR -> TR
        }
    }
}
