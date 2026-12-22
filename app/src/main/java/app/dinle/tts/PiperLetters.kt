package app.dinle.tts

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.NumberSpeller
import java.text.Normalizer

/**
 * Text for a Piper voice trained on letters instead of espeak's phonemes (`"phoneme_type": "text"`, for example
 * uk_UA-ukrainian_tts). Such a voice knows only its own alphabet, so phonemes come out as a short noise.
 *
 * Piper trains these voices on lowercase, decomposed text ("ї" as "і" and U+0308), and the voice was heard to drop the
 * composed letters. It has no digits either, and nothing behind it reads them, so numbers are spelled here, and the
 * titles that it slurs when clipped are written out.
 */
object PiperLetters {
    private val sentenceEnd = Regex("(?<=[.?!])\\s+")

    /** In front of a name, "вул." as the preposition before it asks. */
    private val ukrainian = Regex(
        "(?<!\\p{L})(?:(на|по|у|в|при) (?=[Вв]ул))?([Пп]роф|[Вв]ул|[Пп]росп|[Аа]кад|[Дд]оц|[Іі]м)\\.(?=\\s+\\p{Lu})",
    )

    private fun writtenOut(text: String, language: BookLanguage): String {
        if (language != BookLanguage.UK) return text
        return ukrainian.replace(text) { m ->
            val before = m.groupValues[1]
            when (m.groupValues[2].lowercase()) {
                "проф" -> "професор"
                "вул" -> if (before.isEmpty()) "вулиця" else "$before вулиці"
                "просп" -> "проспект"
                "акад" -> "академік"
                "доц" -> "доцент"
                else -> "імені"
            }
        }
    }

    /** One array of codepoints per sentence, as [PiperSentences.synthesizeAll] takes them. */
    fun sentences(text: String, language: BookLanguage): List<IntArray> {
        // First the dots that end nothing ("вул. Садова"), or each would be cut off as a sentence.
        val spoken = NumberSpeller.spell(PiperSentences.joinAbbreviations(writtenOut(text, language), language), language)
        return spoken.split(sentenceEnd)
            .filter { sentence -> sentence.any(Char::isLetter) }
            .map { Normalizer.normalize(it.lowercase(language.locale), Normalizer.Form.NFD).codePoints().toArray() }
    }
}
