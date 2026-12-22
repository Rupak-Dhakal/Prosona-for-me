package app.dinle.tts

import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.CommaBreathPlanner
import app.dinle.core.text.SpeechNormalizer
import app.dinle.core.tts.SynthesisParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Spec v3 §5.1: Supertonic gets the planner's tempo as is; the hidden 1.05 baseline is gone. */
class SupertonicGenerationTest {
    @Test
    fun normalSpeedReachesTheModelAsOnePointZero() {
        val config = SupertonicGeneration.config(SynthesisParams(BookLanguage.TR, speed = 1.0f), voiceCount = 10, text = "")
        assertEquals(1.0f, config.speed, 0f)
    }

    @Test
    fun theCalibratedTempoIsForwardedUnscaled() {
        for (language in BookLanguage.entries - BookLanguage.VI) for (speed in listOf(0.5f, 0.9f, 0.96f, 1.05f, 2.0f)) {
            for (text in listOf("", "x".repeat(240))) {
                val config = SupertonicGeneration.config(SynthesisParams(language, speed = speed), voiceCount = 10, text = text)
                assertEquals("$language at speed $speed", speed, config.speed, 0f)
            }
        }
    }

    /** v1.8.0: in long Vietnamese sentences the model plans twice the time they need: stalls, repeats, lost words. */
    @Test
    fun longVietnameseSentencesArePacedInsideTheRangeTheModelCanSpeak() {
        fun vi(speed: Float, length: Int) =
            SupertonicGeneration.config(SynthesisParams(BookLanguage.VI, speed = speed), voiceCount = 10, text = "x".repeat(length)).speed
        for (speed in listOf(0.5f, 0.9f, 1.05f, 2.0f)) assertEquals("a short one is right as it is", speed, vi(speed, 30), 1e-4f)
        for (length in listOf(75, 240)) {
            // The three presets stay apart, in the same proportion as in every other language.
            assertEquals(1.44f, vi(0.90f, length), 1e-4f)
            assertEquals(1.536f, vi(0.96f, length), 1e-4f)
            assertEquals(1.68f, vi(1.05f, length), 1e-4f)
            // Outside 1.2 to 2.0 words are lost, so the slowest and the fastest settings stop there.
            assertEquals(1.2f, vi(0.5f, length), 1e-4f)
            assertEquals(2.0f, vi(2.0f, length), 1e-4f)
        }
        val byLength = (0..240).map { vi(0.9f, it) }
        assertEquals("no jump back and no step between two lengths", byLength.sorted(), byLength)
        assertTrue(byLength.zipWithNext().all { (a, b) -> b - a < 0.02f })
    }

    @Test
    fun stepsLanguageSeedAndSpeakerAreKept() {
        val config = SupertonicGeneration.config(
            SynthesisParams(BookLanguage.TR, voiceId = 12, speed = 0.9f, numSteps = 3),
            voiceCount = 10,
            text = "",
        )
        assertEquals(3, config.numSteps)
        assertEquals(9, config.sid) // clamped to the model's speakers
        assertEquals(mapOf("lang" to "tr", "seed" to "42"), config.extra)
    }

    // ---- v1.7.0: Turkish circumflexes are folded only on the way into Supertonic ----

    private fun tr(text: String): String = SupertonicGeneration.sanitizeForSupertonic(text, BookLanguage.TR)

    @Test
    fun lowercaseCircumflexesFoldToTheirPlainVowels() {
        assertEquals(
            "Hala kağıt üstünde milli bir mahkum hikayesi yazıyor.",
            tr("Hâlâ kâğıt üstünde millî bir mahkûm hikâyesi yazıyor."),
        )
        assertEquals(
            "Hala rüzgarda kar bekliyor, ama bu kar değil.",
            tr("Hala rüzgârda kar bekliyor, ama bu kâr değil."),
        )
    }

    @Test
    fun uppercaseCircumflexesFoldAndCapitalIKeepsItsDot() {
        assertEquals("Adem, İman, Üsküdar, RÜZGAR", tr("Âdem, Îman, Üsküdar, RÜZGÂR"))
        assertEquals("MİLLİ MAHKUM", tr("MİLLÎ MAHKÛM"))
    }

    @Test
    fun decomposedCircumflexesFoldTheSameWayAndAStrayMarkIsDropped() {
        // a/i/u/A/I/U followed by U+0302 COMBINING CIRCUMFLEX ACCENT, as some EPUBs encode them.
        assertEquals("Hala milli İman RÜZGAR", tr("Ha\u0302la\u0302 milli\u0302 I\u0302man RÜZGA\u0302R"))
        assertEquals("ok", tr("\u0302o\u0302k"))
    }

    @Test
    fun everyOtherTurkishLetterIsLeftByteIdentical() {
        val letters = "çÇğĞıIİiöÖşŞüÜ aeouAEOU"
        assertEquals(letters, tr(letters))
        val sentence = "Işık, ılık süt içen çocuğun gözünde İstanbul'u gördü; ÖĞÜŞÇ."
        assertEquals(sentence, tr(sentence))
    }

    @Test
    fun englishTextIsNotTouched() {
        val text = "The rôle of Âdem in the café — millî? No."
        assertEquals(text, SupertonicGeneration.sanitizeForSupertonic(text, BookLanguage.EN))
    }

    @Test
    fun otherLanguagesReachTheModelUntouched() {
        // sherpa decomposes accents itself: with 2.0.3, NFC and NFD input give the same samples for Spanish and German.
        for ((language, text) in listOf(
            BookLanguage.ES to "Mañana el pingüino comió allá, ¿sí? ¡Él también! ÁÉÍÓÚÜÑ",
            BookLanguage.DE to "Schöne Grüße, Mädchen, über die Straße. ÄÖÜẞ",
            BookLanguage.UK to "Їхній ґанок і п'ять єдиних щитів. ІЇЄҐЙ",
            BookLanguage.RU to "Ещё ёлка, объём и мышь. ЁЙЪЫЭ",
        )) {
            assertEquals(text, SupertonicGeneration.sanitizeForSupertonic(text, language))
            assertEquals(language.tag, SupertonicGeneration.config(SynthesisParams(language), voiceCount = 10, text = "").extra?.get("lang"))
        }
    }

    /** v1.8.0: the model reads straight through "॥"; the display text is never touched, only what the engine is given. */
    @Test
    fun dandasReachTheModelAsFullStops() {
        fun hi(text: String) = SupertonicGeneration.sanitizeForSupertonic(text, BookLanguage.HI)
        assertEquals("वह आया. फिर चला गया.", hi("वह आया। फिर चला गया॥"))
        assertEquals("वह आया. फिर गया. बस.", hi("वह आया । फिर गया।बस।।"))
        assertEquals("“चलो.” दायकु फल चारि. एक.", hi("“चलो।” दायकु फल चारि॥ १ ॥"))
        assertEquals("क्या? हाँ! तीन दशमलव पाँच रुपये, ठीक है.", hi("क्या? हाँ! 3.5 रुपये, ठीक है."))
        assertEquals("राम। गया॥", SupertonicGeneration.sanitizeForSupertonic("राम। गया॥", BookLanguage.EN))
        assertEquals("hi", SupertonicGeneration.config(SynthesisParams(BookLanguage.HI), voiceCount = 10, text = "").extra?.get("lang"))
    }

    /** v1.8.0: digits and "؛" come out garbled, so words and "،" are given instead. Harakat and "؟" stay as they are. */
    @Test
    fun arabicReachesTheModelInWordsItCanRead() {
        fun ar(text: String) = SupertonicGeneration.sanitizeForSupertonic(text, BookLanguage.AR)
        assertEquals("جاء المساء، ثم نام الجميع.", ar("جاء المساء؛ ثم نام الجميع."))
        assertEquals("مَنْ أَنْتَ؟ قال، لا أحد!", ar("مَنْ أَنْتَ؟ قال، لا أحد!"))
        for (text in listOf("قرأ 25 صفحة.", "قرأ ٢٥ صفحة.")) {
            assertTrue(ar(text), ar(text).none { it.isDigit() })
            assertEquals(ar("قرأ 25 صفحة."), ar(text))
        }
        assertEquals("पच्चीस؛", SupertonicGeneration.sanitizeForSupertonic("25؛", BookLanguage.HI))
        assertEquals("ar", SupertonicGeneration.config(SynthesisParams(BookLanguage.AR), voiceCount = 10, text = "").extra?.get("lang"))
    }

    /** v1.8.0: the main voice garbles digits everywhere but in English; Turkish arrives spelled (speakText). */
    @Test
    fun onlyEnglishDigitsReachTheModel() {
        for (language in BookLanguage.entries) {
            val given = SupertonicGeneration.sanitizeForSupertonic(SpeechNormalizer.normalize("a 1923, 45.", language), language)
            assertEquals("$language: $given", language == BookLanguage.EN, given.any { it.isDigit() })
        }
        assertEquals("mille neuf cent vingt-trois.", SupertonicGeneration.sanitizeForSupertonic("1923.", BookLanguage.FR))
    }

    @Test
    fun allTenVoicesAreSelectableInEveryLanguage() {
        for (language in BookLanguage.entries) {
            val sids = (0..9).map { SupertonicGeneration.config(SynthesisParams(language, voiceId = it), voiceCount = 10, text = "").sid }
            assertEquals((0..9).toList(), sids)
        }
    }

    @Test
    fun everyTurkishCommaClauseIsFoldedLikeTheWholeSentence() {
        // v1.7.1: a breathing sentence reaches the engine clause by clause; each call folds its own circumflexes.
        val display = "Hâlâ bu MİLLÎ meseleyi düşünen yorgun adam, mahkûm gibi odasında sessizce dolaşıp duruyordu."
        val clauses = CommaBreathPlanner.split(display, BookLanguage.TR)
        assertEquals(2, clauses.size)
        val folded = clauses.map { SupertonicGeneration.sanitizeForSupertonic(it, BookLanguage.TR) }
        assertEquals(SupertonicGeneration.sanitizeForSupertonic(display, BookLanguage.TR), folded.joinToString(" "))
        assertEquals("Hala bu MİLLİ meseleyi düşünen yorgun adam,", folded[0])
        assertEquals("mahkum gibi odasında sessizce dolaşıp duruyordu.", folded[1])
    }
}
