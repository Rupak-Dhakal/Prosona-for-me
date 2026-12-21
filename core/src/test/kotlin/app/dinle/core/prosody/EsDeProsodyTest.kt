package app.dinle.core.prosody

import app.dinle.core.model.BookLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.8.0: Spanish and German quote marks and clause words, scoped so EN and TR read exactly as before. */
class EsDeProsodyTest {
    private val es = LanguageProsodyRules.of(BookLanguage.ES)
    private val de = LanguageProsodyRules.of(BookLanguage.DE)
    private val en = LanguageProsodyRules.of(BookLanguage.EN)

    @Test
    fun germanClosingQuotesAreSkippedBeforeTheMark() {
        assertEquals(TrailingMark.QUESTION_OR_EXCLAMATION, de.trailingMark("„Wo warst du?“"))
        assertEquals(TrailingMark.PERIOD, de.trailingMark("»Komm herein.«"))
        assertEquals(TrailingMark.ELLIPSIS, de.trailingMark("‚Vielleicht…‘"))
        // English keeps its v1 closers: “ is an opener there.
        assertEquals(TrailingMark.NONE, en.trailingMark("„Wo warst du?“"))
    }

    @Test
    fun germanAndSpanishDialogueOpenAndClose() {
        assertTrue(de.opensDialogue("„Komm herein“, sagte sie."))
        assertTrue(de.closesDialogue("Er rief: „Halt!“"))
        assertTrue(es.opensDialogue("—¿Vienes? —preguntó."))
        assertTrue(es.closesDialogue("«¿Por qué?»"))
        assertFalse(en.opensDialogue("„Komm herein“, sagte sie."))
    }

    @Test
    fun spanishAsideAfterAnInvertedMarkStillCloses() {
        assertEquals(TrailingMark.NONE, es.trailingMark("¿Y Ana — la mayor —"))
        assertEquals(TrailingMark.PAUSE_DASH, es.trailingMark("¿Y Ana —"))
    }

    @Test
    fun germanCommaInsideQuotesIsJudgedWithinThem() {
        val text = "„Ja, gern“, sagte die alte Frau am Fenster und lächelte dabei sehr freundlich in den Garten."
        assertEquals(listOf(text), CommaBreathPlanner.split(text, BookLanguage.DE))
    }

    @Test
    fun spanishAndGermanShortListsTakeNoBreath() {
        val es = "Compramos pan, leche y huevos en la tienda de la esquina antes de volver a casa."
        assertEquals(listOf(es), CommaBreathPlanner.split(es, BookLanguage.ES))
        val de = "Wir kauften Brot, Milch und Eier im kleinen Laden an der Ecke, bevor wir nach Hause gingen."
        assertEquals(2, CommaBreathPlanner.split(de, BookLanguage.DE).size)
        assertTrue(CommaBreathPlanner.split(de, BookLanguage.DE).first().endsWith("Ecke,"))
    }
}
