package app.dinle.core.prosody

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.SpeechNormalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.1 intra-sentence comma breathing: where a long sentence may breathe. Every case reads display text; the
 * planner never sees speakText, so a dash the normalizer turned into a comma is never a breath.
 */
class CommaBreathPlannerTest {
    private val en = BookLanguage.EN
    private val tr = BookLanguage.TR

    private fun split(text: String, language: BookLanguage = en): List<String> = CommaBreathPlanner.split(text, language)

    private fun assertWhole(text: String, language: BookLanguage = en) {
        assertEquals(listOf(CommaBreathPlanner.Clause(0, text.length)), CommaBreathPlanner.clauses(text, language))
        assertEquals(listOf(text), split(text, language))
    }

    // ---- real sentences --------------------------------------------------------------------------------------------

    @Test
    fun hamletBreathesAtItsComma() {
        val clauses = split("And then it started, like a guilty thing upon a fearful summons.")
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summons."), clauses)
        // Both sides clear the floor: the left clause is exactly 4 words and 20 characters, its comma included.
        assertEquals(20, clauses[0].length)
    }

    @Test
    fun aLongTurkishSentenceBreathesAndKeepsItsCircumflexes() {
        val text = "Hâlâ bu millî meseleyi düşünen yorgun adam, mahkûm gibi odasında sessizce dolaşıp duruyordu."
        val clauses = split(text, tr)
        assertEquals(
            listOf("Hâlâ bu millî meseleyi düşünen yorgun adam,", "mahkûm gibi odasında sessizce dolaşıp duruyordu."),
            clauses,
        )
        assertEquals(text, clauses.joinToString(" "))
        assertTrue(clauses.joinToString("").let { "â" in it && "î" in it && "û" in it })
    }

    @Test
    fun clausesAreTrimmedInOrderAndInsideTheText() {
        val text = "  And then it started, like a guilty thing upon a fearful summons.  "
        val clauses = CommaBreathPlanner.clauses(text, en)
        assertEquals(2, clauses.size)
        assertEquals(2, clauses[0].start)
        assertEquals(text.trimEnd().length, clauses[1].end)
        assertTrue(clauses[0].end < clauses[1].start)
        assertEquals("And then it started,", clauses[0].text(text))
    }

    // ---- short sentences and the floor -----------------------------------------------------------------------------

    @Test
    fun shortSentencesAreNeverSplit() {
        assertWhole("Well, I think so.")
        assertWhole("Evet, bence de.", tr)
        assertWhole("")
        assertWhole("   ")
    }

    @Test
    fun threeWordsAreTooFewEvenWithTwentyFiveCharacters() {
        val left = "Quietly everything froze,"
        assertEquals(25, left.length)
        assertWhole("$left like a guilty thing upon a fearful summons.")
    }

    @Test
    fun nineteenCharactersAreTooFewEvenWithFourWords() {
        val left = "And then it starts,"
        assertEquals(19, left.length)
        assertWhole("$left like a guilty thing upon a fearful summons.")
        // The floor holds on the right side too: 4 words but 19 characters, then 3 words in 31.
        assertWhole("And then it started, like a guilty ring.")
        assertWhole("And then it started, unquestionably terribly slowly.")
    }

    @Test
    fun fourWordsAndTwentyCharactersOnBothSidesSplit() {
        assertEquals(listOf("And then it started,", "like a guilty thing."), split("And then it started, like a guilty thing."))
    }

    // ---- lists -----------------------------------------------------------------------------------------------------

    @Test
    fun aShortSerialListIsNeverBroken() {
        assertWhole("He bought apples, pears, and sweet golden oranges from the quiet market.")
        assertWhole("Pazardan elma, armut, kiraz ve taze şeftali alarak eve döndü.", tr)
        assertWhole("We could take one, two, or three of the old wooden boats across the lake tonight.")
        assertWhole("The house was cold, dark, and silent when we finally arrived home after midnight.")
    }

    @Test
    fun aCoordinatedListTailAfterALongHeadIsNotBroken() {
        // One comma only, but "armut ve muz" / "cheese and a bottle" is the tail of a list, not a new clause.
        assertWhole("Annem bana sabah erkenden pazardan elma, armut ve muz getirdi akşamüstü.", tr)
        assertWhole("She carefully packed into the old leather bag some bread, cheese and a bottle of wine.")
        assertWhole("Köyden ayrılırken yanına eski bir çanta, birkaç kitap veya mektup aldı.", tr)
    }

    @Test
    fun aClauseOpenerIsNotMistakenForAListItem() {
        assertEquals(
            listOf("I went home early that evening,", "but John and Mary stayed at the party until midnight."),
            split("I went home early that evening, but John and Mary stayed at the party until midnight."),
        )
        assertEquals(
            listOf("Bütün gün kapının önünde bekledi,", "ama annesi ve babası hiç gelmedi."),
            split("Bütün gün kapının önünde bekledi, ama annesi ve babası hiç gelmedi.", tr),
        )
    }

    @Test
    fun longListItemsStillBreathe() {
        assertEquals(
            listOf(
                "We crossed the frozen northern river,",
                "climbed the steep and rocky hill,",
                "and rested in the shadow of the ruined tower.",
            ),
            split("We crossed the frozen northern river, climbed the steep and rocky hill, and rested in the shadow of the ruined tower."),
        )
    }

    // ---- numbers, quotes and asides --------------------------------------------------------------------------------

    @Test
    fun aThousandsCommaIsNeverASplitPoint() {
        // The comma after "1,000," is a real clause comma, but its left side is 4 words in 18 characters.
        assertWhole("In the year 1,000, the quiet northern village still stood by the frozen river.")
        assertEquals(
            listOf("In the distant year 1,000,", "the quiet northern village still stood by the frozen river."),
            split("In the distant year 1,000, the quiet northern village still stood by the frozen river."),
        )
    }

    @Test
    fun aTurkishDecimalCommaIsNeverASplitPoint() {
        assertWhole("Kumaşın metresi tam 3,5 liraydı ve kimse bu fiyata itiraz etmedi.", tr)
        assertEquals(
            listOf("Ölçülen sıcaklık tam 3,5 dereceydi,", "ama köydeki herkes üşüdüğünü söylüyordu."),
            split("Ölçülen sıcaklık tam 3,5 dereceydi, ama köydeki herkes üşüdüğünü söylüyordu.", tr),
        )
    }

    @Test
    fun aCommaWithNoSpaceAfterItIsNotAClauseComma() {
        assertWhole("The old manuscript listed the values a,b and c,d in a very long and tidy column.")
    }

    @Test
    fun dashesAreNeverBreathsEvenThoughSpeakTextTurnsThemIntoCommas() {
        val display = "The old house — built long before the war — stood silent on the hill."
        assertWhole(display)
        // The normalizer folds the dash aside into commas, and planning on that string would breathe: proof the
        // planner must read display text.
        val speak = SpeechNormalizer.normalize(display, en)
        assertEquals("The old house, built long before the war, stood silent on the hill.", speak)
        assertEquals(2, CommaBreathPlanner.clauses(speak, en).size)

        assertWhole("Ali – o yorgun ve yaşlı adam – kapının önünde sessizce bekliyordu.", tr)
    }

    @Test
    fun aShortQuotedOrBracketedAsideIsNeverBroken() {
        assertWhole("After a long and painful silence the old man finally whispered “yes, sir” and turned away from the window.")
        assertWhole("After a long and painful silence the old man finally whispered \"yes, sir\" and turned away from the window.")
        assertWhole("The old captain (who, as everyone knew, had sailed for forty years) stood silent at the wheel.")
    }

    @Test
    fun longQuotedSpeechBreathesInsideItsQuotes() {
        assertEquals(
            listOf("“I have been waiting for you all morning,", "and you never even bothered to call me.”"),
            split("“I have been waiting for you all morning, and you never even bothered to call me.”"),
        )
    }

    @Test
    fun aCommaThatClosesAQuoteBreathesAfterTheQuoteMark() {
        assertEquals(
            listOf("“I have waited for you all morning long,”", "she said quietly to the old man."),
            split("“I have waited for you all morning long,” she said quietly to the old man."),
        )
    }

    // ---- the cap ---------------------------------------------------------------------------------------------------

    @Test
    fun aRunOnSentenceStopsAtTheSplitCap() {
        val chunks = listOf(
            "We walked along the river", "we crossed the old bridge", "we climbed the steep hill",
            "we rested under the oak", "we ate our cold bread", "we watched the grey clouds",
            "we heard the distant bells", "we lit a small warm fire", "we told our old stories",
            "we sang a quiet song", "and then we finally slept.",
        )
        val text = chunks.joinToString(", ")
        assertEquals(10, text.count { it == ',' })
        val clauses = split(text)
        assertEquals(CommaBreathPlanner.MAX_SPLITS + 1, clauses.size)
        assertEquals(chunks.take(3).map { "$it," }, clauses.take(3))
        assertEquals(chunks.drop(3).joinToString(", "), clauses.last())
    }

    @Test
    fun theFloorIsFourWordsAndTwentyCharacters() {
        assertEquals(4, CommaBreathPlanner.MIN_WORDS)
        assertEquals(20, CommaBreathPlanner.MIN_CHARS)
        assertEquals(3, CommaBreathPlanner.MAX_SPLITS)
        assertFalse(split("And then it started, like a guilty thing.").size > 2)
    }
}
