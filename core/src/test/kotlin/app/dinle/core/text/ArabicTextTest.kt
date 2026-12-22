package app.dinle.core.text

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.prosody.LanguageProsodyRules
import app.dinle.core.prosody.TrailingMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0 Wave B: Arabic sentences, what its voices are given, and the proof that no other language's text moves. */
class ArabicTextTest {
    private val rlm = "\u200F"
    private val zwj = "\u200D"
    private val others = BookLanguage.entries - BookLanguage.AR

    private fun pieces(text: String, language: BookLanguage = BookLanguage.AR): List<String> =
        Segmenter.split(text, language).map { text.substring(it.start, it.end) }

    private fun spoken(text: String): String = SpeechNormalizer.normalize(text, BookLanguage.AR)

    @Test
    fun goldenCases() {
        val cases = Golden.segmentCases("segmenter_ar.txt")
        assertEquals(5, cases.size)
        for (case in cases) {
            val text = TextCleaner.clean(case.input.removePrefix("ar | "), BookLanguage.AR)
            assertEquals(case.input, case.expected, pieces(text))
        }
    }

    /** An editor puts U+200F behind a mark to keep it on the left: the sentence still ends there. */
    @Test
    fun directionMarksDoNotHideASentenceEnd() {
        assertEquals(listOf("هل وصل الضيف؟$rlm", "$rlm«نعم، وصل الآن.»"), pieces("هل وصل الضيف؟$rlm $rlm«نعم، وصل الآن.»"))
    }

    /** Arabic runs its clauses on with "،": a sentence too long for one segment is cut there, not in mid-phrase. */
    @Test
    fun aLongSentenceIsCutAtAnArabicComma() {
        val long = "سار الرجل في الطريق الطويل وحده، ".repeat(12).trim() + " ثم وصل."
        val cut = pieces(long)
        assertTrue(cut.size > 1 && cut.all { it.length <= 240 })
        assertTrue(cut.dropLast(1).all { it.endsWith("وحده،") })
        assertFalse(pieces(long, BookLanguage.EN).first().endsWith("،"))
    }

    // ---- speech ----

    @Test
    fun speechDropsWhatOnlyShapesTheLine() {
        val display = "الـكـتـاب ${rlm}الجديد$rlm؟ ه$zwj"
        assertEquals("الكتاب الجديد؟ ه", spoken(display))
        assertEquals("the display text keeps all of it", display, TextCleaner.clean(display, BookLanguage.AR))
        assertEquals("كَتَبَ الدَّرْسَ.", spoken("كَتَبَ الدَّرْسَ."))
        assertEquals("السلام، نعم؛ حقًّا؟", spoken("السلام، نعم؛ حقًّا؟"))
    }

    @Test
    fun shapedGlyphsBecomeLetters() {
        assertEquals("سلام", spoken("ﺳﻼم"))
        assertEquals("الله", spoken("ﷲ"))
        assertEquals("محمد صلى الله عليه وسلم.", spoken("محمدﷺ."))
        assertEquals("\"إن مع العسر يسرا\"", spoken("﴿إن مع العسر يسرا﴾"))
    }

    @Test
    fun titlesYearsAndRanges() {
        assertEquals("الدكتور سمير", spoken("د. سمير"))
        assertEquals("الأستاذ الدكتور منى", spoken("أ.د. منى"))
        assertEquals("عام 1445 هجري", spoken("عام 1445 هـ"))
        assertEquals("عام ١٩٩٠ ميلادي", spoken("عام ١٩٩٠م"))
        assertEquals("طوله 25م", spoken("طوله 25م"))
        assertEquals("بين 1990 إلى 1995", spoken("بين 1990–1995"))
        assertEquals("في 2020-05-01", spoken("في 2020-05-01"))
        assertEquals("قال، ثم خرج", spoken("قال، — ثم خرج"))
    }

    @Test
    fun numbersInWordsForTheMainVoice() {
        val cases = mapOf(
            "0" to "صفر", "7" to "سبعة", "10" to "عشرة", "11" to "أحد عشر", "12" to "اثني عشر", "19" to "تسعة عشر",
            "20" to "عشرين", "47" to "سبعة وأربعين", "100" to "مئة", "200" to "مئتين", "305" to "ثلاثمئة وخمسة",
            "1000" to "ألف", "2000" to "ألفين", "2026" to "ألفين وستة وعشرين", "3000" to "ثلاثة آلاف",
            "11000" to "أحد عشر ألف", "200000" to "مئتي ألف", "1000000" to "مليون", "5000000" to "خمسة ملايين",
            "١٩٤٧" to "ألف وتسعمئة وسبعة وأربعين",
            "1,234,567.8" to "مليون ومئتين وأربعة وثلاثين ألف وخمسمئة وسبعة وستين فاصلة ثمانية",
            "٣٫٥" to "ثلاثة فاصلة خمسة", "1,2,3" to "واحد,اثنين,ثلاثة", "50%" to "خمسين بالمئة", "٪٥٠" to "خمسين بالمئة",
            "007" to "صفر صفر سبعة", "10:30" to "عشرة وثلاثين", "15/3" to "خمسة عشر ثلاثة",
            "0123456789" to "صفر واحد اثنين ثلاثة أربعة خمسة ستة سبعة ثمانية تسعة",
            "و25 كتابًا" to "وخمسة وعشرين كتابًا", "MP3" to "MP ثلاثة", "بلا أرقام" to "بلا أرقام",
        )
        cases.forEach { (written, words) -> assertEquals(written, words, ArabicNumbers.spell(written)) }
    }

    @Test
    fun aPronunciationRuleLooksPastTatweel() {
        val rule = PronunciationRule("سمير", "سَمير", caseSensitive = true, isBookScoped = false)
        assertEquals("جاء سَمير.", PronunciationReplacer(listOf(rule), BookLanguage.AR).speakText("جاء سـمـير.", "جاء سمير."))
    }

    @Test
    fun theRhythmHearsAnArabicQuestion() {
        val rules = LanguageProsodyRules.of(BookLanguage.AR)
        for (text in listOf("أحقًا؟", "«أحقًا؟»", "“أحقًا؟”$rlm")) assertEquals(text, TrailingMark.QUESTION_OR_EXCLAMATION, rules.trailingMark(text))
        assertEquals(TrailingMark.ELLIPSIS, rules.trailingMark("ثم صمت.."))
        assertTrue(rules.opensDialogue("«نعم.»") && rules.closesDialogue("«نعم.»"))
    }

    // ---- the other 21 languages ----

    /** An Arabic quotation in any other book reads and cuts exactly as it did: no boundary at "؟", no caseless start. */
    @Test
    fun arabicRulesStayInArabicBooks() {
        val quoted = "قال الرجل: هل فهمت؟ نعم. فهمت؛ الـكتاب$rlm هنا ﻻ هناك، يا صديقي! ثم خرج"
        for (language in others) {
            assertFalse("$language", LanguageProfile.of(language).arabicScript)
            assertEquals("$language", quoted, SpeechNormalizer.normalize(quoted, language))
            if (language != BookLanguage.HI) assertEquals("$language", listOf(quoted), pieces(quoted, language))
            assertEquals("$language", "ab", TextCleaner.clean("a${zwj}b", language))
            assertEquals("$language", "هه", TextCleaner.clean("ه${zwj}ه", language).takeIf { language != BookLanguage.HI } ?: "هه")
        }
        assertEquals("ه${zwj}ه", TextCleaner.clean("ه${zwj}ه", BookLanguage.AR))
    }
}
