package app.dinle.core.text

/**
 * The quote and opener characters a language uses around sentence ends, for [Segmenter]. EN and TR keep the v1 sets
 * exactly, so their segments never move. Spanish adds the inverted marks (`¿`, `¡`); German adds `„…“`, `‚…‘`, `»…«`
 * and `›…‹`, where `“` and `«` close a quote. All but EN and TR also read a dash followed by a lowercase word as
 * narration ("—¿Vienes? —preguntó."), not a new line of dialogue.
 *
 * The v1.8.0 Wave-A languages share a few styles instead of one set each: [DEFAULT] (`“…”`, `«…»`), [FRENCH]
 * (`« … »` with inner spaces), [SAME_MARK] (`”…”`, `»…»`) and [LOW_HIGH] (`„…”`, `„…“`, `»…«`), the last two also with
 * ordinal dates. `“` and `«` right after a full stop, with no space, can only close, so one low-high set serves all.
 */
internal class SentenceMarks private constructor(
    val closers: String = CLOSERS,
    val openers: String = OPENERS,
    val tokenPrefix: String = TOKEN_PREFIX,
    val narrationDash: Boolean,
    /** A dot after a number of at most this many digits is an ordinal ("1. Dünya", "3. Oktober"); 0: never. */
    val ordinalDigits: Int = 0,
    /** Marks that also close after a space: French "« Viens ! » Il partit." */
    val spacedClosers: String = "",
    /** Marks that end a sentence whatever follows, even without a space: the Devanagari danda and double danda. */
    val dandas: String = "",
    /** The script has no capitals, so any letter may start a sentence, but not after dots that only trail off. */
    val caseless: Boolean = false,
    /** Marks that end a sentence as `?` does, on top of `. ! ? …`. */
    val moreTerminators: String = "",
    /** Marks a sentence too long for one segment may be cut after. */
    val clauseMarks: String = CLAUSE_MARKS,
    /** In a caseless script "ई.पू." is an abbreviation if no part of it is longer than this; a longer one lacks its space. */
    val dottedPartMax: Int = Int.MAX_VALUE,
    /** One-letter units that follow a number and may end a sentence, unlike an initial: "عام 1990 م." */
    val units: String = "",
) {
    companion object {
        private const val CLOSERS = "\"”’»)]"
        private const val OPENERS = "\"“«‘"
        private const val TOKEN_PREFIX = "\"“«‘'([{"
        private const val CLAUSE_MARKS = ";:,"

        /** A language whose own marks are not known yet. */
        val DEFAULT: SentenceMarks = SentenceMarks(narrationDash = true)

        val EN: SentenceMarks = SentenceMarks(narrationDash = false)
        val TR: SentenceMarks = SentenceMarks(narrationDash = false, ordinalDigits = Int.MAX_VALUE)
        val ES: SentenceMarks = SentenceMarks(CLOSERS + "›", OPENERS + "¿¡›", TOKEN_PREFIX + "¿¡›", narrationDash = true)

        // Two digits keep "am 3. Oktober" and "im 19. Jahrhundert" whole while "Das war 1990. Dann" still splits.
        val DE: SentenceMarks = SentenceMarks(
            CLOSERS + "“‘«‹", OPENERS + "„‚»›", TOKEN_PREFIX + "„‚»›", narrationDash = true, ordinalDigits = 2,
        )

        val FRENCH: SentenceMarks = SentenceMarks(CLOSERS + "›", OPENERS + "‹", TOKEN_PREFIX + "‹", narrationDash = true, spacedClosers = "»›")
        val SAME_MARK: SentenceMarks = sameMark(ordinalDigits = 0)
        val SAME_MARK_ORDINALS: SentenceMarks = sameMark(ordinalDigits = 2)
        val LOW_HIGH: SentenceMarks = lowHigh(ordinalDigits = 0)
        val LOW_HIGH_ORDINALS: SentenceMarks = lowHigh(ordinalDigits = 2)

        // Hindi quotes with “…” and ‘…’, and often with the typewriter ones. Two digits: "1. परिचय" is a list number.
        val HINDI: SentenceMarks = SentenceMarks(
            CLOSERS + "'", OPENERS + "'([", narrationDash = true, ordinalDigits = 2, dandas = "।॥", caseless = true,
        )

        // «…» first, then “…” either way round and the ornate ﴿…﴾ of a verse. Direction marks may stand between a full
        // stop and the space after it, or before a sentence's first letter. "م." after a number is "AD", or metres.
        val ARABIC: SentenceMarks = SentenceMarks(
            CLOSERS + "'“›\uFD3E" + ArabicText.DIRECTION_MARKS,
            OPENERS + "'”‹([\uFD3F" + ArabicText.DIRECTION_MARKS,
            TOKEN_PREFIX + "”‹\uFD3F" + ArabicText.DIRECTION_MARKS,
            narrationDash = true,
            ordinalDigits = 2,
            caseless = true,
            moreTerminators = "؟",
            clauseMarks = "$CLAUSE_MARKS،؛",
            dottedPartMax = 2,
            units = "م",
        )

        private fun sameMark(ordinalDigits: Int): SentenceMarks =
            SentenceMarks(CLOSERS + "›", OPENERS + "”»’›", TOKEN_PREFIX + "”»’›", narrationDash = true, ordinalDigits)

        // ” and ’ also open: Danish ”…”, and the Dutch "’s Avonds" at the start of a sentence.
        private fun lowHigh(ordinalDigits: Int): SentenceMarks =
            SentenceMarks(CLOSERS + "“‘«‹", OPENERS + "„‚»›”’", TOKEN_PREFIX + "„‚»›”’", narrationDash = true, ordinalDigits)
    }
}
