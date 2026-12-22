package app.dinle.core.prosody

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.ArabicText

/** The punctuation that ends a segment once closing quotes and brackets are skipped. */
enum class TrailingMark { ELLIPSIS, PAUSE_DASH, QUESTION_OR_EXCLAMATION, PERIOD, NONE }

/**
 * Language-aware punctuation reading for [ProsodyPlanner] (§5.2). Speaker-independent: it sees quote marks and
 * dashes, never who speaks. A language with its own endings and marks is one more instance, named in its
 * [LanguageProfile].
 */
class LanguageProsodyRules private constructor(
    private val ellipsisEndings: List<String>,
    private val quotes: String = QUOTES,
    private val openers: String = OPENERS,
    private val closers: String = CLOSERS,
) {
    fun trailingMark(displayText: String): TrailingMark {
        val core = displayText.trimEnd { it.isWhitespace() || it in closers }
        if (ellipsisEndings.any { core.endsWith(it) }) return TrailingMark.ELLIPSIS
        return when (core.lastOrNull()) {
            null -> TrailingMark.NONE
            in DASHES -> if (closesAside(core)) TrailingMark.NONE else TrailingMark.PAUSE_DASH
            '?', '!', '؟' -> TrailingMark.QUESTION_OR_EXCLAMATION
            '.', '।', '॥' -> TrailingMark.PERIOD
            else -> TrailingMark.NONE
        }
    }

    /** The segment ends on a quote mark, so speech hands over to narration (or the reverse). */
    fun closesDialogue(displayText: String): Boolean = displayText.trimEnd().lastOrNull()?.let { it in quotes } == true

    /** The next segment opens with a quote mark or a dialogue dash. */
    fun opensDialogue(nextDisplayText: String?): Boolean =
        nextDisplayText?.trimStart()?.firstOrNull()?.let { it in quotes || it in DASHES } == true

    /**
     * "Ali — o yorgun adam —": the trailing dash closes an aside, which reads as a comma, not a pause. An odd number
     * of dashes of the same kind before it means one is still open; a leading dialogue dash ("— Ama ben —") opens the
     * line, not an aside, and an en dash between digits ("1990–1995") is a range, not an aside mark.
     */
    private fun closesAside(core: String): Boolean {
        val dash = core.last()
        val body = core.dropLast(1)
        var from = body.indexOfFirst { !it.isWhitespace() && it !in openers }
        if (from < 0) return false
        if (body[from] in DASHES) from++
        return (from until body.length).count { body[it] == dash && !isNumberRange(body, it) } % 2 == 1
    }

    private fun isNumberRange(text: String, at: Int): Boolean =
        text[at] == EN_DASH && text.getOrNull(at - 1)?.isDigit() == true && text.getOrNull(at + 1)?.isDigit() == true

    companion object {
        private const val EN_DASH = '–'
        private const val DASHES = "—–"
        private const val QUOTES = "\"“”«»"
        private const val OPENERS = "\"“«‘'(["
        private const val CLOSERS = "\"”’'»›)]}"

        /** English, and any language whose own marks are not known yet. */
        internal val BASE: LanguageProsodyRules = LanguageProsodyRules(ellipsisEndings = listOf("...", "…"))

        // TDK writes a trailing-off question or exclamation as "?.." / "!..", two dots after the mark.
        internal val TR: LanguageProsodyRules = LanguageProsodyRules(ellipsisEndings = listOf("...", "…", "?..", "!.."))

        // Spanish opens questions and exclamations with ¿ ¡; German quotes as „…“, ‚…‘, »…« or ›…‹.
        internal val ES: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…"),
            quotes = QUOTES + "‹›",
            openers = OPENERS + "¿¡‹",
            closers = CLOSERS,
        )
        internal val DE: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…"),
            quotes = QUOTES + "„‹›",
            openers = OPENERS + "„‚»›",
            closers = CLOSERS + "“‘«‹",
        )

        // «…» and “…” either way round, the ornate ﴿…﴾ of a verse, and direction marks around any of them.
        internal val ARABIC: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…", ".."),
            openers = "$OPENERS‹”\uFD3F${ArabicText.DIRECTION_MARKS}",
            closers = "$CLOSERS“\uFD3E${ArabicText.DIRECTION_MARKS}",
        )

        // Shared by the v1.8.0 Wave-A languages: ”…” and »…» (Swedish, Finnish) or „…”, „…“ and »…« (the others).
        internal val SAME_MARK: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…"),
            quotes = QUOTES + "‹›",
            openers = OPENERS + "”»’›",
            closers = CLOSERS,
        )
        internal val LOW_HIGH: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…"),
            quotes = QUOTES + "„‹›",
            openers = OPENERS + "„‚»›”’",
            closers = CLOSERS + "“‘«‹",
        )

        // Ukrainian and Russian: the low-high marks, and "?.." / "!.." trail off as in Turkish.
        internal val EAST_SLAVIC: LanguageProsodyRules = LanguageProsodyRules(
            ellipsisEndings = listOf("...", "…", "?..", "!.."),
            quotes = QUOTES + "„‹›",
            openers = OPENERS + "„‚»›”’",
            closers = CLOSERS + "“‘«‹",
        )

        fun of(language: BookLanguage): LanguageProsodyRules = LanguageProfile.of(language).prosodyRules
    }
}
