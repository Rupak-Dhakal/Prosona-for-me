package app.dinle.tts

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.Abbreviations

/**
 * Turns piper-phonemize's per-clause output into the utterances SherpaPiperEngine synthesizes one at a time.
 *
 * Why one sherpa call per sentence: with several sentences sherpa-onnx batches them (maxNumSentences = 1) and
 * only continues to the next batch if the JNI progress callback returns non-zero; a single sentence never takes
 * that path. On device, "Dr. Smith met 3 friends at 5:30 p.m." stopped after "Doctor", i.e. exactly at the first
 * sentence boundary. Driving the loop ourselves makes "speak every sentence" independent of that path.
 *
 * Why merge: espeak ends a sentence at an abbreviation dot ("Dr.", "p.m." before a capital) but marks it as an
 * abbreviation, so piper-phonemize appends no "." phoneme. Such a fragment is joined to the next sentence so it
 * is not spoken with a sentence-final fall ("Doctor." … "Smith").
 */
object PiperSentences {
    private val sentenceEnds: Set<Int> = setOf('.'.code, '?'.code, '!'.code)
    private const val SPACE: Int = ' '.code

    // A whole word (inner dots allowed, "z.B."; vowel signs too, "डॉ.") and its final dot, with more text after it.
    private val dottedWord = Regex("(?<![\\p{L}\\p{M}\\p{N}.])(\\p{L}(?:[\\p{L}\\p{M}.]*[\\p{L}\\p{M}])?)\\.(?=\\s+\\S)")

    // Up to two digits, like the Segmenter's German ordinals: "3. Oktober", "19. Jahrhundert", never "1990. Dann".
    private val germanOrdinal = Regex("(?<![\\p{L}\\p{N}.,])(\\d{1,2}\\.\\s+)(\\p{Lu})")

    /**
     * Text for espeak, which in Spanish and German ends a sentence at the dot of "Av. Mayor", "sog. Meister" or
     * "3. Oktober" and, unlike "Dr." in English, gives the fragment a real "." phoneme that [prepare] cannot tell from
     * a sentence end. The Segmenter already ruled that these dots end nothing, so by the same rules:
     * - an abbreviation or initial inside the text loses its dot; espeak reads the word the same without it;
     * - the word after a German ordinal starts lowercase, which is how espeak knows an ordinal ("dritte", not "drei.").
     *   Its pronunciation does not depend on case.
     * Only the phonemizer sees the result. English and Turkish pass through unchanged.
     */
    fun joinAbbreviations(text: String, language: BookLanguage): String {
        val profile = LanguageProfile.of(language)
        if (!profile.joinsAbbreviationsForEspeak) return text
        val nonBreaking = Abbreviations.nonBreaking(language)
        val joined = dottedWord.replace(text) { m ->
            val word = m.groupValues[1]
            // Without capitals any single letter is an initial, and so is a dotted run ("आई.ए.एस."); in Arabic only one of
            // short parts ("أ.م.د."), as in the Segmenter.
            val initial = when {
                !profile.caseless -> word.length == 1 && word[0].isUpperCase()
                profile.arabicScript -> word.split('.').let { parts -> parts.all { it.length <= 2 } && (parts.size > 1 || word.length == 1) }
                else -> word.length == 1 || '.' in word
            }
            if (initial || word.lowercase(language.locale) in nonBreaking) word else m.value
        }
        if (!profile.lowercasesAfterOrdinalForEspeak) return joined
        return germanOrdinal.replace(joined) { m -> m.groupValues[1] + m.groupValues[2].lowercase(language.locale) }
    }

    fun prepare(raw: Array<IntArray>): List<IntArray> {
        val out = ArrayList<IntArray>(raw.size)
        var pending: IntArray? = null
        for (sentence in raw) {
            if (sentence.isEmpty()) continue
            val joined = pending?.let { it + SPACE + sentence } ?: sentence
            if (joined.last() in sentenceEnds) {
                out += joined
                pending = null
            } else {
                pending = joined
            }
        }
        pending?.let { out += it }
        return out
    }

    /** Calls [generate] for each sentence in order and concatenates the audio; null once [isCancelled]. */
    fun synthesizeAll(
        sentences: List<IntArray>,
        isCancelled: () -> Boolean,
        generate: (IntArray) -> FloatArray,
    ): FloatArray? {
        val chunks = ArrayList<FloatArray>(sentences.size)
        for (sentence in sentences) {
            if (isCancelled()) return null
            chunks += generate(sentence)
        }
        if (isCancelled()) return null
        val out = FloatArray(chunks.sumOf { it.size })
        var at = 0
        for (c in chunks) {
            c.copyInto(out, at)
            at += c.size
        }
        return out
    }
}
