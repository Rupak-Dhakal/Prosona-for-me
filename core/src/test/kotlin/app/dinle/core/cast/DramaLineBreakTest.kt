package app.dinle.core.cast

import app.dinle.core.cast.CastFixtures.analyze
import app.dinle.core.cast.CastFixtures.lines
import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.EpubFixtures
import app.dinle.core.epub.RawBlock
import app.dinle.core.epub.XhtmlBlockExtractor
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.3: a play printed with `<br/>` (cue, then speech, in one `<p>`) shows its lines apart, and the cast found in it
 * (cues, speakers, spans, offsets) is exactly what v1.5.2 found when each `<br/>` was a space.
 */
class DramaLineBreakTest {
    private val body = """
        <h2>ACT I</h2>
        <p>SCENE I. Elsinore. A platform before the Castle.</p>
        <p>Enter Francisco and Barnardo, two sentinels.</p>
        <p>BARNARDO.<br/>Who’s there?<br/></p>
        <p>FRANCISCO.<br/>Nay, answer me. Stand and unfold yourself.<br/></p>
        <p>BARNARDO.<br/>Long live the King!<br/></p>
        <p>FRANCISCO.<br/>Barnardo?<br/></p>
        <p>BARNARDO.<br/>He.<br/></p>
        <p>FRANCISCO.<br/>You come most carefully upon your hour.<br/></p>
        <p>BARNARDO.<br/>’Tis now struck twelve. Get thee to bed, Francisco.<br/></p>
        <p>FRANCISCO.<br/>For this relief much thanks.<br/>’Tis bitter cold,<br/>And I am sick at heart.<br/></p>
        <p>Enter Horatio and Marcellus.</p>
        <p>HORATIO.<br/>Friends to this ground.<br/></p>
        <p>MARCELLUS.<br/>And liegemen to the Dane.<br/></p>
        <p>FRANCISCO.<br/>Give you good night.<br/></p>
        <p>MARCELLUS.<br/>O, farewell, honest soldier, who hath reliev’d you?<br/></p>
        <p>HORATIO. [Aside.] A piece of him.</p>
    """.trimIndent()

    private val blocks: List<RawBlock> = XhtmlBlockExtractor.extract(EpubFixtures.xhtml("hamlet", body))
    private val now: ChapterText = BookIndexer.assemble(0, blocks, BookLanguage.EN)
    private val before: ChapterText =
        BookIndexer.assemble(0, blocks.map { RawBlock(it.kind, it.text.replace('\n', ' ')) }, BookLanguage.EN)

    @Test
    fun cuesAndSpeechShowOnTheirOwnLines() {
        val shown = now.blocks.map { now.text.substring(it.start, it.end) }
        assertTrue("BARNARDO.\nWho’s there?" in shown)
        assertTrue("FRANCISCO.\nFor this relief much thanks.\n’Tis bitter cold,\nAnd I am sick at heart." in shown)
    }

    @Test
    fun offsetsSegmentsAndSpeakTextAreThoseOfV152() {
        assertEquals(before.text.length, now.text.length)
        assertEquals(before.blocks, now.blocks)
        assertEquals(before.segments, now.segments)
    }

    @Test
    fun theCastIsExactlyTheOneFoundBefore() {
        val withBreaks = analyze(BookLanguage.EN, now)
        val withSpaces = analyze(BookLanguage.EN, before)
        assertEquals(CastStyle.DRAMA, withBreaks.style)
        assertEquals(withSpaces, withBreaks)
        assertEquals(listOf("Francisco", "Barnardo", "Horatio", "Marcellus"), withBreaks.characters.map { it.canonicalName })

        val spoken = lines(withBreaks, now)
        assertEquals("[cue] Barnardo: BARNARDO.", spoken.first())
        assertTrue("Barnardo: Who’s there?" in spoken)
        // A speech over three verse lines is one span (the Segmenter's one sentence, as in v1.5.2); it shows the breaks.
        assertTrue("Francisco: For this relief much thanks.\n’Tis bitter cold,\nAnd I am sick at heart." in spoken)
    }
}
