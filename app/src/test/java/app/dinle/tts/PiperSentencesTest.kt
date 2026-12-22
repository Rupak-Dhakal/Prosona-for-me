package app.dinle.tts

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.SpeechNormalizer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PiperSentencesTest {
    private fun cps(s: String): IntArray = s.codePoints().toArray()
    private fun str(a: IntArray): String = String(a, 0, a.size)

    // What piper-phonemize returns for "Dr. Smith met 3 friends at 5:30 p.m.": espeak ends a clause at "Dr."
    // but flags the dot as an abbreviation, so that sentence gets no "." phoneme.
    private val drSmith = arrayOf(cps("dˈɑːktɚ"), cps("smˈɪθ mˈɛt θɹˈiː fɹˈɛndz æt fˈaɪv θˈɜːɾi pˌiːˈɛm."))

    @Test fun abbreviationSentenceJoinsTheNextOne() {
        val out = PiperSentences.prepare(drSmith)
        assertEquals(listOf("dˈɑːktɚ smˈɪθ mˈɛt θɹˈiː fɹˈɛndz æt fˈaɪv θˈɜːɾi pˌiːˈɛm."), out.map(::str))
    }

    @Test fun realSentencesStaySeparateAndNoneIsDropped() {
        val raw = arrayOf(cps("wʌn."), cps("tˈuː?"), cps("θɹˈiː!"), cps("fˈɔːɹ"))
        assertEquals(listOf("wʌn.", "tˈuː?", "θɹˈiː!", "fˈɔːɹ"), PiperSentences.prepare(raw).map(::str))
    }

    @Test fun emptySentencesAreSkipped() {
        val raw = arrayOf(IntArray(0), cps("ɐ."), IntArray(0), cps("b."))
        assertEquals(listOf("ɐ.", "b."), PiperSentences.prepare(raw).map(::str))
        assertEquals(emptyList<String>(), PiperSentences.prepare(arrayOf(IntArray(0))).map(::str))
    }

    @Test fun everySentenceIsSynthesizedAndConcatenatedInOrder() {
        val sentences = PiperSentences.prepare(arrayOf(cps("ɐ."), cps("b."), cps("c.")))
        val seen = mutableListOf<String>()
        val out = PiperSentences.synthesizeAll(sentences, isCancelled = { false }) { s ->
            seen += str(s)
            FloatArray(2) { (seen.size).toFloat() }
        }
        assertEquals(listOf("ɐ.", "b.", "c."), seen)
        assertArrayEquals(floatArrayOf(1f, 1f, 2f, 2f, 3f, 3f), out, 0f)
    }

    @Test fun cancellationBetweenSentencesReturnsNull() {
        val sentences = PiperSentences.prepare(arrayOf(cps("ɐ."), cps("b."), cps("c.")))
        var calls = 0
        val out = PiperSentences.synthesizeAll(sentences, isCancelled = { calls >= 1 }) { calls++; FloatArray(1) }
        assertNull(out)
        assertEquals(1, calls)
    }

    // ---- v1.8.0: ES/DE dots that espeak would end a sentence at. The phonemes each form gives were checked against
    // piper-phonemize: "Av. Mayor" → two sentences, "Av Mayor" → one; "3. Oktober" → "drei.", "3. oktober" → "dritte".

    private fun es(s: String): String = PiperSentences.joinAbbreviations(s, BookLanguage.ES)
    private fun de(s: String): String = PiperSentences.joinAbbreviations(s, BookLanguage.DE)

    @Test fun spanishAbbreviationsDoNotEndASentence() {
        assertEquals("El Sr García y la Sra Núñez vieron al Dr Ruiz.", es("El Sr. García y la Sra. Núñez vieron al Dr. Ruiz."))
        assertEquals("Vive en la Av Mayor.", es("Vive en la Av. Mayor."))
        assertEquals("¿El Gral Prim? «S A Pérez»", es("¿El Gral. Prim? «S. A. Pérez»"))
    }

    @Test fun germanAbbreviationsDoNotEndASentence() {
        assertEquals("Er kam z B heute, d h Peter bzw Anna.", de("Er kam z. B. heute, d. h. Peter bzw. Anna."))
        assertEquals("Der sog Meister von St Peter zahlte 5 Mio Euro.", de("Der sog. Meister von St. Peter zahlte 5 Mio. Euro."))
    }

    @Test fun germanOrdinalsReadAsOrdinalsInsideTheSentence() {
        assertEquals("Er kam am 3. oktober an.", de("Er kam am 3. Oktober an."))
        assertEquals("Am 3. und 4. mai, im 19. jahrhundert.", de("Am 3. und 4. Mai, im 19. Jahrhundert."))
        assertEquals("Die 2. übung.", de("Die 2. Übung."))
    }

    @Test fun realSentenceEndsKeepTheirDots() {
        assertEquals("Llegó tarde. Comió bien.", es("Llegó tarde. Comió bien."))
        assertEquals("Llegó el Sr.", es("Llegó el Sr.")) // nothing follows: the final dot stays
        assertEquals("Das war 1990. Dann ging er. Anna blieb.", de("Das war 1990. Dann ging er. Anna blieb."))
        assertEquals("Eran 3. Luego se fue.", es("Eran 3. Luego se fue.")) // Spanish has no dotted ordinal before a word
    }

    @Test fun englishAndTurkishReachThePhonemizerUnchanged() {
        for (s in listOf("Dr. Smith met J. R. Jones on 3. October.", "Sn. Kaya, 3. Ahmet'i Av. Can'a sordu.")) {
            assertEquals(s, PiperSentences.joinAbbreviations(s, BookLanguage.EN))
            assertEquals(s, PiperSentences.joinAbbreviations(s, BookLanguage.TR))
        }
    }

    @Test fun afterTheNormalizerNoAbbreviationDotIsLeftInside() {
        fun spoken(s: String, l: BookLanguage) = PiperSentences.joinAbbreviations(SpeechNormalizer.normalize(s, l), l)
        assertEquals(
            "Er kam zum Beispiel am 3. oktober, das heißt Peter beziehungsweise Anna kam.",
            spoken("Er kam z. B. am 3. Oktober, d. h. Peter bzw. Anna kam.", BookLanguage.DE),
        )
        assertEquals("El Señor García y la Señora Paz.", spoken("El Sr. García y la Sra. Paz.", BookLanguage.ES))
    }

    /** The dot of a Cyrillic abbreviation or initial goes; the one that ends the sentence stays. */
    @Test fun cyrillicAbbreviationsAreJoinedForEspeak() {
        assertEquals("На ул Гоголя жил А С Пушкин.", PiperSentences.joinAbbreviations("На ул. Гоголя жил А. С. Пушкин.", BookLanguage.RU))
        assertEquals("Він бачив проф Ґалаґана. Їдьмо!", PiperSentences.joinAbbreviations("Він бачив проф. Ґалаґана. Їдьмо!", BookLanguage.UK))
    }

    /** espeak-ng ends a clause at each of these dots; the danda and a full stop that ends a sentence stay. */
    @Test fun devanagariAbbreviationsAreJoinedForEspeak() {
        fun hi(s: String) = PiperSentences.joinAbbreviations(s, BookLanguage.HI)
        assertEquals("कल डॉ शर्मा और ए पी जे अब्दुल कलाम मिले। वे ख़ुश थे।", hi("कल डॉ. शर्मा और ए. पी. जे. अब्दुल कलाम मिले। वे ख़ुश थे।"))
        assertEquals("वह आई.ए.एस अफ़सर बनी. सब हँसे.", hi("वह आई.ए.एस. अफ़सर बनी. सब हँसे."))
    }

    /** Only a run of one- and two-letter parts is an abbreviation: Arabic text often lacks the space after a full stop. */
    @Test fun arabicAbbreviationsAreJoinedForEspeak() {
        fun ar(s: String) = PiperSentences.joinAbbreviations(s, BookLanguage.AR)
        assertEquals("وصل أ.م.د خالد إلى القاعة. جلس الجميع.", ar("وصل أ.م.د. خالد إلى القاعة. جلس الجميع."))
        assertEquals("نام الولد.ثم صحا. ضحك.", ar("نام الولد.ثم صحا. ضحك."))
    }

    @Test fun everyLanguageHasAnEspeakFallbackVoice() {
        assertEquals(
            "en-us tr es de fr pt-br id vi sv da fi it nl pl cs hu hr ro uk ru hi ar",
            BookLanguage.entries.joinToString(" ") { LanguageProfile.of(it).espeakVoice },
        )
    }
}
