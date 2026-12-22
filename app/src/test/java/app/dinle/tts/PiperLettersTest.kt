package app.dinle.tts

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Normalizer

/** v1.8.0: uk_UA-ukrainian_tts reads letters; given espeak's phonemes it made a fifth of a second of noise. */
class PiperLettersTest {
    private fun raw(text: String): List<String> = PiperLetters.sentences(text, BookLanguage.UK).map { String(it, 0, it.size) }
    private fun letters(text: String): List<String> = raw(text).map { Normalizer.normalize(it, Normalizer.Form.NFC) }

    // The voice's own alphabet, from its tokens.txt. Quotes are not in it; sherpa skips what it does not know.
    private val alphabet = " !',-.:;?абвгґдеєжзиіїйклмнопрстуфхцчшщьюя\u0301\u0306\u0308—".toSet()

    @Test
    fun lettersAreLowercaseAndDecomposed() {
        assertEquals(listOf("і\u0308і\u0308 чаи\u0306."), raw("Її чай."))
    }

    @Test
    fun oneUtterancePerSentence() {
        assertEquals(listOf("ти чув дощ?", "так!", "сад зелений."), letters("Ти чув дощ? Так! Сад зелений."))
        assertEquals(emptyList<String>(), letters("... ?"))
    }

    @Test
    fun abbreviationsDoNotCutAndNumbersAreWords() {
        assertEquals(listOf("професор коваленко живе на вулиці садовій."), letters("Проф. Коваленко живе на вул. Садовій."))
        assertEquals(listOf("вулиця садова, стор п'ять."), letters("Вул. Садова, стор. 5."))
        val spoken = raw("У 1923 році вона мала 45 кімнат, 3,5 % і п'ять.")
        assertEquals(1, spoken.size)
        assertEquals(emptySet<Char>(), spoken.single().toSet() - alphabet)
    }
}
