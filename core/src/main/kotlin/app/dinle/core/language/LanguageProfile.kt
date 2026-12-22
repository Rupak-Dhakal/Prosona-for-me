package app.dinle.core.language

import app.dinle.core.cast.VoiceProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.SentenceMarks

/**
 * Everything the app knows about one *book* language, as data: one row of [LanguageProfiles]. UI languages are a
 * separate list (`AppLanguage` in :app), so a language can be read aloud long before the app is translated into it.
 *
 * Every default is the Tier-1 behaviour of a language that is only a tag so far, and each errs on the quiet side: no
 * abbreviation is expanded, no comma breath is taken, no speaker is named and no voice is cast automatically. The text
 * defaults decide segment offsets, so changing one that a shipped language uses needs a `TEXT_PIPELINE_VERSION` bump.
 *
 * Behaviour that is an algorithm of one language rather than data (Turkish suffixes, the English pronoun "I") stays
 * next to that algorithm, and every other language simply does not take it.
 */
class LanguageProfile internal constructor(
    val language: BookLanguage,

    // ---- names and voices ----

    /** The language's own name for itself ("Türkçe"), shown wherever a book language is named. */
    val endonym: String = defaultEndonym(language),
    /** The Supertonic 3 model reads this language. Off until known: the model fails on a language it was not trained on. */
    val readBySupertonic: Boolean = false,
    /** Piper has a voice for this language. Where it has none, the main voice reads on through heat, in fewer steps. */
    val hasPiperVoices: Boolean = true,
    /** The espeak-ng voice for a Piper model whose metadata names none. */
    val espeakVoice: String = language.tag,
    /** The Supertonic voices after their ear audit; null while they only have provisional profiles. */
    internal val auditedVoices: List<VoiceProfile>? = null,

    // ---- reading direction ----

    /**
     * Books in this language read right to left: their pages, taps and margins mirror, whatever the app's own language
     * is. It is display only (offsets stay logical), so it never needs a `TEXT_PIPELINE_VERSION` bump.
     */
    val isRtl: Boolean = false,

    // ---- text → segments and speakText ----

    /**
     * Devanagari text: zero-width joiners are part of the spelling, a danda ends a sentence and no letter has a case. It
     * decides the display text itself, so a book whose language changes across it is re-indexed (`EpubImporter`).
     */
    val devanagari: Boolean = false,
    /**
     * Arabic writing: `؟` ends a sentence, no letter has a case, and speech and search look past tatweel and harakat. Like
     * [devanagari] it decides the display text (joiners; the order of a PDF's letters), so crossing it re-indexes the book.
     */
    val arabicScript: Boolean = false,
    /** Lowercase tokens, without the final dot, after which a "." never ends a sentence. */
    internal val nonBreaking: Set<String> = emptySet(),
    /** Written form → spoken form; longer keys that contain shorter ones come first. */
    internal val expansions: Map<String, String> = emptyMap(),
    internal val sentenceMarks: SentenceMarks = SentenceMarks.DEFAULT,
    /** Drops the soundless `¿ ¡` and folds `‹ ›` to a plain quote. Off for EN and TR: their speakText never changes. */
    internal val foldsExtraMarks: Boolean = true,
    /** "Kapitel" in "Kapitel IV": heading words before a Roman numeral, on top of the English and Turkish ones. */
    internal val romanKeywords: List<String> = emptyList(),
    /** The language's own number and ordinal spelling, run after the abbreviations. */
    internal val spellNumbers: (String) -> String = { it },
    /** espeak ends a sentence at this language's abbreviation dots, so they are dropped on the way into it. */
    val joinsAbbreviationsForEspeak: Boolean = true,
    /** espeak reads "3. Oktober" as an ordinal only when the next word starts lowercase. */
    val lowercasesAfterOrdinalForEspeak: Boolean = false,

    // ---- prosody ----

    internal val prosodyRules: LanguageProsodyRules = LanguageProsodyRules.BASE,
    /** Null: no comma breaths, because a list ("apples, pears and plums") cannot be told from a clause yet. */
    internal val breathWords: CommaBreathPlanner.Words? = null,
    internal val breathQuotes: CommaBreathPlanner.QuoteMarks = CommaBreathPlanner.QuoteMarks.BASE,

    // ---- cast ----

    /** `„…“` and `»…«` open dialogue. */
    internal val lowHighQuotes: Boolean = false,
    // Suppliers: the word lists are split on first use, and only for the languages a book needs.
    internal val femaleNames: () -> Set<String> = { emptySet() },
    internal val maleNames: () -> Set<String> = { emptySet() },
    /** Whose given names are looked up next, in order (Ophelia in a Turkish play). */
    internal val nameFallbacks: List<BookLanguage> = listOf(BookLanguage.EN, BookLanguage.TR),
    internal val speechVerbs: () -> Set<String> = { emptySet() },

    // ---- PDF chapters without a title: "Page 31", "Pages 1–15" ----

    internal val pageWord: String = "Page",
    internal val pagesWord: String = "Pages",

    // ---- sample sentences, in the book's language ----

    /** What a narrator voice previews with. */
    val previewLine: String = endonym,
    /** What a character's voice previews with; `%s` is the name. */
    private val introduction: String = "%s",
    /** The debug Voice test's sentence: the marks, letters and abbreviations its ear audit listens for. */
    val voiceTestLine: String = previewLine,
) {
    /** The script has no capital letters, so nothing can be told from the case of a word. */
    val caseless: Boolean get() = devanagari || arabicScript

    fun introduce(name: String): String = introduction.replace("%s", name)

    companion object {
        fun of(language: BookLanguage): LanguageProfile = LanguageProfiles.byLanguage.getValue(language)

        private fun defaultEndonym(language: BookLanguage): String {
            val locale = language.locale
            return locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        }
    }
}
