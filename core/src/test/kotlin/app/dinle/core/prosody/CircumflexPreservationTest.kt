package app.dinle.core.prosody

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.epub.XhtmlBlockExtractor
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.SpeechNormalizer
import app.dinle.core.text.TextCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Turkish â/î/û (and Â/Î/Û) must reach both display text and speakText as single precomposed code points: a stray
 * U+0302 is a separate display char (offsets) and Supertonic cannot map it. Whether Supertonic's own NFKD step then
 * voices the decomposed form correctly is an on-device check (spec v3 §6 A4), not something :core can see.
 */
class CircumflexPreservationTest {
    private val combiningCircumflex = '̂'
    private val words = "Hâlâ kâğıt millî mahkûm HÂLÂ MİLLÎ MAHKÛM"

    @Test
    fun cleanerComposesDecomposedCircumflexes() {
        val decomposed = "Hâlâ kâğıt millî mahkûm HÂLÂ MİLLÎ MAHKÛM"
        val cleaned = TextCleaner.clean(decomposed)
        assertEquals(words, cleaned)
        assertFalse(combiningCircumflex in cleaned)
    }

    @Test
    fun epubExtractionKeepsPrecomposedCircumflexes() {
        val blocks = XhtmlBlockExtractor.extract("<p>Hâlâ bekliyordu… Ali millî bir kâğıt buldu.</p>")
        assertEquals(listOf(RawBlock(BlockKind.PARAGRAPH, "Hâlâ bekliyordu… Ali millî bir kâğıt buldu.")), blocks)
    }

    @Test
    fun speechNormalizerKeepsCircumflexesInBothLanguages() {
        for (language in BookLanguage.entries) {
            val spoken = SpeechNormalizer.normalize("$words.", language)
            for (c in "âîûÂÎÛ") assertTrue("$language lost $c: $spoken", c in spoken)
            assertFalse(combiningCircumflex in spoken)
        }
    }

    @Test
    fun indexedChapterKeepsCircumflexesInDisplayAndSpeech() {
        val chapter = BookIndexer.assemble(
            0,
            listOf(RawBlock(BlockKind.PARAGRAPH, "Hâlâ bekliyordu… Millî marş çaldı. Mahkûm HÂLÂ susuyordu.")),
            BookLanguage.TR,
        )
        assertEquals("Hâlâ bekliyordu… Millî marş çaldı. Mahkûm HÂLÂ susuyordu.", chapter.text)
        val speech = chapter.segments.joinToString(" ") { it.speakText }
        for (word in listOf("Hâlâ", "Millî", "Mahkûm", "HÂLÂ")) assertTrue("speakText lost $word: $speech", word in speech)
        assertFalse(combiningCircumflex in speech)
    }

    @Test
    fun plannerReadsCircumflexedDisplayTextWithoutLosingTheBoundary() {
        val chapter = BookIndexer.assemble(
            0,
            listOf(RawBlock(BlockKind.PARAGRAPH, "Hâlâ bekliyordu… Millî marş çaldı. Mahkûm HÂLÂ susuyordu.")),
            BookLanguage.TR,
        )
        val first = SegmentContext.of(chapter, 0)
        assertEquals("Hâlâ bekliyordu…", first.displayText)
        val plan = ProsodyPlanner.plan(first, BookLanguage.TR, ProsodyPreset.CALM, 1.0f, 1.0f)
        assertEquals(BoundaryType.ELLIPSIS_OR_PAUSE_DASH, plan.boundaryType)
    }
}
