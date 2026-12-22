package app.dinle.core.language

import app.dinle.core.cast.CastLexicon
import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.text.Abbreviations
import app.dinle.core.text.RomanNumerals
import app.dinle.core.text.SentenceMarks
import app.dinle.core.text.SpanishOrdinals
import app.dinle.core.text.TurkishNumbers

/**
 * The one table of book languages. Adding a language is a `BookLanguage` entry and, once something about it is known,
 * a row here; without a row it gets the Tier-1 defaults of [LanguageProfile]. Long word lists live beside the code that
 * explains them and are only referenced from here. The Tier-1 rows of v1.8.0 are in [WaveALanguages] and [WaveBLanguages].
 */
internal object LanguageProfiles {
    private val rows: List<LanguageProfile> = listOf(
        LanguageProfile(
            BookLanguage.EN,
            endonym = "English",
            readBySupertonic = true,
            espeakVoice = "en-us",
            auditedVoices = VoiceCatalog.english,
            nonBreaking = Abbreviations.enNonBreaking,
            expansions = Abbreviations.enExpansions,
            sentenceMarks = SentenceMarks.EN,
            foldsExtraMarks = false,
            joinsAbbreviationsForEspeak = false,
            breathWords = CommaBreathPlanner.Words.EN,
            femaleNames = CastLexicon::englishFemale,
            maleNames = CastLexicon::englishMale,
            nameFallbacks = listOf(BookLanguage.TR),
            speechVerbs = CastLexicon::englishSpeechVerbs,
            previewLine = "The evening was quiet, and the lamps were lit one by one along the street.",
            introduction = "Hello, I am %s.",
            voiceTestLine = "Dr. Smith met 3 friends at 5:30 p.m.",
        ),
        LanguageProfile(
            BookLanguage.TR,
            endonym = "Türkçe",
            readBySupertonic = true,
            auditedVoices = VoiceCatalog.turkish,
            nonBreaking = Abbreviations.trNonBreaking,
            expansions = Abbreviations.trExpansions,
            sentenceMarks = SentenceMarks.TR,
            foldsExtraMarks = false,
            spellNumbers = TurkishNumbers::normalize,
            joinsAbbreviationsForEspeak = false,
            prosodyRules = LanguageProsodyRules.TR,
            breathWords = CommaBreathPlanner.Words.TR,
            femaleNames = CastLexicon::turkishFemale,
            maleNames = CastLexicon::turkishMale,
            nameFallbacks = listOf(BookLanguage.EN),
            speechVerbs = CastLexicon::turkishSpeechVerbs,
            pageWord = "Sayfa",
            pagesWord = "Sayfa",
            previewLine = "Akşam sessizdi; sokak boyunca lambalar birer birer yandı.",
            introduction = "Merhaba, ben %s.",
            voiceTestLine = "Prof. Dr. Ayşe Kaya 1923'te 3. kez İstanbul'a geldi; %50 indirim vardı.",
        ),
        LanguageProfile(
            BookLanguage.ES,
            endonym = "Español",
            readBySupertonic = true,
            nonBreaking = Abbreviations.esNonBreaking,
            expansions = Abbreviations.esExpansions,
            sentenceMarks = SentenceMarks.ES,
            romanKeywords = RomanNumerals.spanishKeywords,
            spellNumbers = SpanishOrdinals::normalize,
            prosodyRules = LanguageProsodyRules.ES,
            breathWords = CommaBreathPlanner.Words.ES,
            femaleNames = CastLexicon::spanishFemale,
            maleNames = CastLexicon::spanishMale,
            speechVerbs = CastLexicon::spanishSpeechVerbs,
            pageWord = "Página",
            pagesWord = "Páginas",
            previewLine = "La tarde era tranquila y las farolas se encendían una a una a lo largo de la calle.",
            introduction = "Hola, soy %s.",
            // v1.8.0, for the ear audit of Voice 0..9: ¿ ? ¡ !, ñ, "Sr." → Señor, "1.º" → primero.
            voiceTestLine = "¿Vendrá mañana el Sr. Núñez? ¡Claro! Su niña cumple años el 1.º de mayo.",
        ),
        LanguageProfile(
            BookLanguage.DE,
            endonym = "Deutsch",
            readBySupertonic = true,
            nonBreaking = Abbreviations.deNonBreaking,
            expansions = Abbreviations.deExpansions,
            sentenceMarks = SentenceMarks.DE,
            romanKeywords = RomanNumerals.germanKeywords,
            lowercasesAfterOrdinalForEspeak = true,
            prosodyRules = LanguageProsodyRules.DE,
            breathWords = CommaBreathPlanner.Words.DE,
            breathQuotes = CommaBreathPlanner.QuoteMarks.DE,
            lowHighQuotes = true,
            femaleNames = CastLexicon::germanFemale,
            maleNames = CastLexicon::germanMale,
            speechVerbs = CastLexicon::germanSpeechVerbs,
            pageWord = "Seite",
            pagesWord = "Seiten",
            previewLine = "Der Abend war still, und entlang der Straße gingen die Laternen eine nach der anderen an.",
            introduction = "Hallo, ich bin %s.",
            // ä ö ü ß, "z. B." → zum Beispiel, and an ordinal date.
            voiceTestLine = "Der 3. Oktober ist schön: Käthe hört z. B. fröhliche Grüße von der Straße.",
        ),
    ) + WaveALanguages.rows + WaveBLanguages.rows

    val byLanguage: Map<BookLanguage, LanguageProfile> = resolve(rows)

    /** Every book language's profile: its row, or the Tier-1 defaults when it has none. */
    fun resolve(rows: List<LanguageProfile>): Map<BookLanguage, LanguageProfile> {
        val known = rows.associateBy { it.language }
        return BookLanguage.entries.associateWith { known[it] ?: LanguageProfile(it) }
    }
}
