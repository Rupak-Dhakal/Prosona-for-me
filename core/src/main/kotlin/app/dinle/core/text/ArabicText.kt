package app.dinle.core.text

import java.text.Normalizer

/** v1.8.0: the characters of Arabic writing that carry layout or vowels, not letters. Shared by speech, search and PDF import. */
internal object ArabicText {
    const val TATWEEL: Char = '\u0640'

    /** Marks that only steer the direction of a line. They stay on the page and mean nothing to the voice or a search. */
    const val DIRECTION_MARKS: String = "\u061C\u200E\u200F\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"

    /** Letters as shaped glyphs (`ﻻ`, `ﷲ`), from the Arabic Presentation Forms blocks. */
    fun isPresentationForm(c: Char): Boolean =
        (c in '\uFB50'..'\uFDFF' && c != '\uFD3E' && c != '\uFD3F') || c in '\uFE70'..'\uFEFC'

    /** Harakat, tanwin, shadda, the dagger alef and the Quranic annotation signs: everything written over or under a letter. */
    fun isMark(c: Char): Boolean =
        c in '\u064B'..'\u065F' || c == '\u0670' || c in '\u0610'..'\u061A' ||
            c in '\u06D6'..'\u06DC' || c in '\u06DF'..'\u06E4' || c == '\u06E7' || c == '\u06E8' || c in '\u06EA'..'\u06ED'

    /** The letters a presentation form stands for (`ﻻ` → `لا`); any other character is itself. */
    fun unfold(c: Char): String =
        if (isPresentationForm(c)) Normalizer.normalize(c.toString(), Normalizer.Form.NFKC).trim() else c.toString()

    /** `ﷺ` is a phrase of its own, printed right against the word before it. */
    private fun isPhrase(c: Char): Boolean = c == '\uFDFA' || c == '\uFDFB'

    /** Not a letter, and no sound: tatweel, direction marks, joiners, Quranic signs. */
    private val silent = Regex("[$TATWEEL$DIRECTION_MARKS\\u200C\\u200D\\u0610-\\u061A\\u06D6-\\u06ED]")
    private val ornateBrackets = Regex("[\\uFD3E\\uFD3F]")

    /**
     * What a voice is given. Measured with the real engines: espeak loses the words around a tatweel, spells `ﻻ` out as a
     * code point and runs over a "؟" followed by U+200F; Supertonic drags a tatweel out for up to a second. Harakat stay:
     * both engines read them, and better than bare text.
     */
    fun forSpeech(text: String): String {
        val letters = if (text.none(::isPresentationForm)) text else buildString(text.length + 16) {
            text.forEachIndexed { i, c ->
                if (isPhrase(c)) append(' ')
                append(unfold(c))
                if (isPhrase(c) && text.getOrNull(i + 1)?.isLetter() == true) append(' ')
            }
        }
        return letters.replace(silent, "").replace(ornateBrackets, "\"")
    }
}
