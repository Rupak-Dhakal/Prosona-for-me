package app.dinle.core.cast

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.DramaMarkup
import app.dinle.core.epub.EpubFixtures
import app.dinle.core.epub.XhtmlBlockExtractor
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** v1.8.1: a play whose speakers are marked cells (`z3998:persona`), not lines in capitals with a period. */
class StandardEbooksDramaTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun shown(body: String): List<String> = XhtmlBlockExtractor.extract(StandardEbooksFixtures.page(body)).map { it.text }

    /** Offsets and sentence numbers of books already imported rest on this text: it passed unchanged before the fix. */
    @Test
    fun theDisplayTextOfAPlayTableIsWhatV180Showed() {
        assertEquals(
            listOf(
                "Act I", "Scene I", "Elsinore. A platform before the castle.",
                "Francisco at his post. Enter to him Bernardo.",
                "Bernardo · Who’s there?",
                "Francisco · Nay, answer me: stand, and unfold yourself.",
                "Bernardo · Long live the king!",
                "Francisco · Bernardo?",
                "Bernardo · He.",
                "Francisco", "For this relief much thanks: ’tis bitter cold,\nAnd I am sick at heart.",
                "Enter Horatio and Marcellus.",
                "Horatio · Friends to this ground.",
                "Marcellus · And liegemen to the Dane.",
                "Francisco", "Bernardo has my place.\nGive you good night. Exit.",
                "Horatio · Aside. A piece of him.",
                "Marcellus\nBernardo · We do, my lord.",
                "First Clown", "I’ll cross it, though it blast me.",
                "Cock crows.",
                "If thou hast any sound, speak to me.",
                "All · Lights, lights!",
            ),
            shown(StandardEbooksFixtures.hamletBody),
        )
    }

    private fun chapter(xhtml: String, index: Int = 0): Pair<ChapterText, DramaMarkup?> {
        val file = EpubFixtures.write(tmp.root, "play$index.epub", mapOf("c.xhtml" to xhtml))
        val entry = Chapter(index, "c.xhtml", "C", 0, 0)
        return BookIndexer.chapterText(file, entry, BookLanguage.EN) to BookIndexer.dramaMarkup(file, entry, BookLanguage.EN)
    }

    private fun analyze(vararg chapters: Pair<ChapterText, DramaMarkup?>): BookCastAnalysis =
        BookCastAnalyzer(BookLanguage.EN).apply { chapters.forEach { (text, markup) -> add(text, markup) } }.finish()

    private fun play(body: String = StandardEbooksFixtures.hamletBody) = chapter(StandardEbooksFixtures.page(body))

    @Test
    fun theSpeakersAreTheOnesInTheSpeakerCells() {
        val cast = analyze(play())
        assertEquals(CastStyle.DRAMA, cast.style)
        // The joint line counts for its first speaker; "All" is nobody's voice.
        assertEquals(
            mapOf("Francisco" to 4, "Bernardo" to 3, "Horatio" to 2, "Marcellus" to 2, "First Clown" to 1),
            cast.characters.associate { it.canonicalName to it.utteranceCount },
        )
    }

    @Test
    fun speechIsVoicedAndDirectionsStayWithTheNarrator() {
        val play = play()
        assertEquals(
            listOf(
                "[cue] Bernardo: Bernardo", "Bernardo: Who’s there?",
                "[cue] Francisco: Francisco", "Francisco: Nay, answer me: stand, and unfold yourself.",
                "[cue] Bernardo: Bernardo", "Bernardo: Long live the king!",
                "[cue] Francisco: Francisco", "Francisco: Bernardo?",
                "[cue] Bernardo: Bernardo", "Bernardo: He.",
                "[cue] Francisco: Francisco",
                "Francisco: For this relief much thanks: ’tis bitter cold,\nAnd I am sick at heart.",
                "[cue] Horatio: Horatio", "Horatio: Friends to this ground.",
                "[cue] Marcellus: Marcellus", "Marcellus: And liegemen to the Dane.",
                "[cue] Francisco: Francisco", "Francisco: Bernardo has my place.", "Francisco: Give you good night.",
                "[cue] Horatio: Horatio", "Horatio: A piece of him.",
                "[cue] Marcellus: Marcellus\nBernardo", "Marcellus: We do, my lord.",
                "[cue] First Clown: First Clown", "First Clown: I’ll cross it, though it blast me.",
                "First Clown: If thou hast any sound, speak to me.",
            ),
            CastFixtures.lines(analyze(play), play.first),
        )
    }

    @Test
    fun everySpanLiesInsideItsSentence() {
        val (text, markup) = play()
        for (span in analyze(text to markup).spans) {
            val sentence = text.segments[span.sentenceIndex]
            assertTrue("$span in $sentence", span.start >= sentence.start && span.end <= sentence.end)
        }
    }

    @Test
    fun anotherNamespacePrefixAndLetterCaseReadTheSame() {
        val renamed = StandardEbooksFixtures.page(StandardEbooksFixtures.hamletBody)
            .replace("epub:type", "ops:type").replace("xmlns:epub", "xmlns:ops").replace("z3998:persona", "Z3998:Persona")
        assertEquals(analyze(play()), analyze(chapter(renamed)))
    }

    @Test
    fun capitalsAndAPeriodInASpeakerCellNameTheSameCharacter() {
        val body = StandardEbooksFixtures.hamletBody.replaceFirst("persona\">Horatio</td>", "persona\">HORATIO.</td>")
        assertEquals(analyze(play()).characters.map { it.key }, analyze(play(body)).characters.map { it.key })
    }

    @Test
    fun aDirectionInsideASpeakerCellIsNotPartOfTheName() {
        val body = StandardEbooksFixtures.hamletBody
            .replace("persona\">Horatio</td>", "persona\">Horatio <i epub:type=\"z3998:stage-direction\">within</i></td>")
        assertEquals(analyze(play()).characters.map { it.key }, analyze(play(body)).characters.map { it.key })
    }

    @Test
    fun theDramatisPersonaeNamesNoSpeakers() {
        val names = (1..15).joinToString("") { """<tr><td epub:type="z3998:persona">Name $it</td><td>a lord</td></tr>""" }
        val list = chapter(EpubFixtures.xhtml("p", """<section epub:type="z3998:dramatis-personae"><table>$names</table></section>"""), 1)
        assertNull(list.second)
        assertEquals(analyze(play()).characters, analyze(play(), list).characters)
    }

    @Test
    fun ordinaryTablesAreNeverAPlay() {
        val rows = (1..30).joinToString("") { "<tr><td>${if (it % 2 == 0) "France" else "Spain"}</td><td>Exports rose in year $it.</td></tr>" }
        val table = chapter(EpubFixtures.xhtml("t", "<p>The trade figures follow.</p><table>$rows</table>"))
        assertNull(table.second)
        assertEquals(BookCastAnalysis.EMPTY, analyze(table))
    }

    @Test
    fun namesMarkedInRunningProseAreNotSpeakers() {
        val prose = (1..30).joinToString("") { """<p>In scene $it <b epub:type="z3998:persona">Hamlet</b> meets the <b epub:type="z3998:persona">Ghost</b>.</p>""" }
        val essay = chapter(EpubFixtures.xhtml("e", prose))
        assertNull(essay.second)
        assertEquals(BookCastAnalysis.EMPTY, analyze(essay))
    }

    @Test
    fun aNovelWithOneMarkedPlaySceneIsNotAPlay() {
        val novel = (1..4).map { c -> chapter(EpubFixtures.xhtml("n", (1..40).joinToString("") { "<p>The road went on past mile $it.</p>" }), c) }
        assertNull(analyze(play(), *novel.toTypedArray()).style)
    }

    @Test
    fun aProjectGutenbergPlayHasNoMarkupAndIsReadByItsText() {
        val body = CastFixtures.hamletLines.joinToString("") { if (it.startsWith("# ")) "<h2>${it.drop(2)}</h2>" else "<p>$it</p>" }
        val gutenberg = chapter(EpubFixtures.xhtml("g", body))
        assertNull(gutenberg.second)
        assertEquals(CastFixtures.analyze(BookLanguage.EN, CastFixtures.chapter(0, BookLanguage.EN, *CastFixtures.hamletLines)), analyze(gutenberg))
    }
}
