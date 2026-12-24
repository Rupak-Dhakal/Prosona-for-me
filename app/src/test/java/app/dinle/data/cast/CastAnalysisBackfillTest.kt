package app.dinle.data.cast

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.DramaMarkup
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.cast.BookCastAnalysis
import app.dinle.core.cast.CastStyle
import app.dinle.core.cast.DetectedCharacter
import app.dinle.core.cast.SpeakerSpan
import app.dinle.core.cast.VoiceAgeTone
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoiceGender
import app.dinle.ui.cast.PersonaAvailability
import app.dinle.ui.cast.personaAvailability
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class CastAnalysisBackfillTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val dao = FakeCastDao()
    private val repo = CastRepository(dao)

    private val dialogue = listOf(
        "“I cannot stay,” said Elizabeth.",
        "“Then go,” said Darcy.",
        "“You are unkind,” said Elizabeth.",
        "“And you are proud,” said Darcy.",
    )

    /** A page of lecture notes: three speech-verb quotations inside analytical paragraphs, as on the device. */
    private val notes = listOf(
        "Week 9: In Another Country",
        "Source: Ernest Hemingway, “In Another Country” (1927).",
        "In the hospital scenes “Speak grammatically!” said the Major, insisting on discipline after everything is lost.",
        "Grief breaks his formal manner. Later “A man must not marry,” the Major said angrily, and walked to the window.",
        "At the last session “I am utterly unable to resign myself,” said the Major quietly, looking at the street.",
        "Question 1: What does the Major's insistence on grammar reveal about him?",
    )
    private val notesBooks = mutableSetOf<String>()

    private fun chapter(i: Int, lines: List<String> = dialogue): ChapterText =
        BookIndexer.assemble(i, lines.map { RawBlock(BlockKind.PARAGRAPH, it) }, BookLanguage.EN)

    private fun book(id: String, chapters: Int = 2) =
        Book(BookId(id), id, null, BookLanguage.EN, (0 until chapters).map { Chapter(it, "c$it", "C", 100, 100 * it) }, null, 1)

    private val books = mutableMapOf<String, Book>()
    private val plays = mutableMapOf<String, Pair<ChapterText, DramaMarkup?>>()
    private val read = mutableListOf<Pair<String, Int>>()
    private var busy = false
    private var failOn: String? = null

    private fun backfill(scheduler: kotlinx.coroutines.test.TestCoroutineScheduler) = CastAnalysisBackfill(
        cast = repo,
        findBook = { books[it.value] },
        chapterText = { b, i ->
            if (b.id.value == failOn) error("broken EPUB")
            read += b.id.value to i
            plays[b.id.value]?.first ?: chapter(i, if (b.id.value in notesBooks) notes else dialogue)
        },
        dramaMarkup = { b, _ -> plays[b.id.value]?.second },
        defaultVoice = { 1 },
        busy = { busy },
        dispatcher = StandardTestDispatcher(scheduler),
        busyPollMs = 1_000,
    )

    private fun add(id: String, epubMissing: Boolean = false) {
        dao.addBook(id, epubMissing = epubMissing)
        books[id] = book(id)
    }

    @Test
    fun everyStaleLinkedBookIsAnalysedOnce() = runTest {
        add("a")
        add("b")
        add("p", epubMissing = true)
        val backfill = backfill(testScheduler)
        assertEquals(2, backfill.run())
        assertEquals(CastStyle.PROSE, repo.cast(BookId("a"))!!.style)
        assertEquals(setOf("Elizabeth", "Darcy"), repo.cast(BookId("b"))!!.characters.map { it.name }.toSet())
        assertFalse(repo.cast(BookId("p"))!!.analyzed)
        assertEquals(0, backfill.run()) // nothing left
    }

    @Test
    fun itWaitsBetweenChaptersWhilePlaybackIsBusy() = runTest {
        add("a")
        busy = true
        val backfill = backfill(testScheduler)
        val job = async { backfill.run() }
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(read.isEmpty())
        busy = false
        advanceTimeBy(1_001)
        assertEquals(1, job.await())
        assertEquals(listOf("a" to 0, "a" to 1), read)
    }

    @Test
    fun analyzeNowDoesNotWaitForPlayback() = runTest {
        add("a")
        busy = true
        assertTrue(backfill(testScheduler).analyzeNow(BookId("a")))
        assertTrue(repo.cast(BookId("a"))!!.analyzed)
    }

    @Test
    fun analyzeNowSkipsAnUpToDateBook() = runTest {
        add("a")
        val backfill = backfill(testScheduler)
        assertTrue(backfill.analyzeNow(BookId("a")))
        assertFalse(backfill.analyzeNow(BookId("a")))
    }

    @Test
    fun aFailingBookIsSkippedAndTheRestGoOn() = runTest {
        add("a")
        add("bad")
        failOn = "bad"
        assertEquals(1, backfill(testScheduler).run())
        assertTrue(repo.cast(BookId("a"))!!.analyzed)
        assertFalse(repo.cast(BookId("bad"))!!.analyzed)
    }

    @Test
    fun theNarratorLockIsTheVoiceAutoCastAvoids() = runTest {
        add("a")
        repo.setNarratorVoice(BookId("a"), 4)
        backfill(testScheduler).run()
        val voices = repo.cast(BookId("a"))!!.characters.map { it.voiceId }
        assertEquals(2, voices.size)
        assertFalse("the narrator's voice is left out of auto-casting: $voices", 4 in voices)
    }

    // ---- v1.7.1: BookCastAnalyzer.VERSION 2 → 3 re-analyses a cached false positive ----

    /** The cast version 2 stored for the lecture notes: Major, Trevor and "American", three lines each. */
    private val falseCast = BookCastAnalysis(
        style = CastStyle.PROSE,
        characters = listOf("Major" to VoiceGender.MALE, "Trevor" to VoiceGender.UNKNOWN, "American" to VoiceGender.UNKNOWN).map { (name, g) ->
            DetectedCharacter(name.lowercase(), name, emptySet(), g, VoiceAgeTone.ADULT, 3)
        },
        spans = listOf(SpeakerSpan(0, 2, 0, 10, "major"), SpeakerSpan(0, 3, 0, 10, "trevor"), SpeakerSpan(0, 4, 0, 10, "american")),
    )

    private suspend fun cachedByVersion2(id: String) {
        add(id)
        notesBooks += id
        repo.writeAnalysis(BookId(id), falseCast, narratorVoice = 1)
        dao.setAnalysis(id, CastStyle.PROSE.name, 7L, 2) // as the v1.7.0 analyzer left it
    }

    @Test
    fun aVersion2FalseCastIsReanalysedToNoDistinctCast() = runTest {
        cachedByVersion2("notes")
        repo.setMode(BookId("notes"), VoiceCastMode.MULTI_VOICE) // the user's explicit pick
        cachedByVersion2("untouched")
        add("novel")
        repo.writeAnalysis(BookId("novel"), falseCast, narratorVoice = 1) // already current: not re-read
        assertEquals(PersonaAvailability.NOT_ANALYZED, personaAvailability(repo.cast(BookId("notes"))))

        assertEquals(2, backfill(testScheduler).run())

        val notes = repo.cast(BookId("notes"))!!
        assertTrue(notes.analyzed)
        assertNull(notes.style)
        assertNotNull(notes.analyzedAt)
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, personaAvailability(notes))
        assertTrue(notes.characters.isEmpty())
        assertTrue(dao.spans.none { it.bookId == "notes" })
        assertEquals(VoiceCastMode.MULTI_VOICE, notes.mode) // an explicit choice is never rewritten
        val untouched = repo.cast(BookId("untouched"))!!
        assertEquals(VoiceCastMode.INHERIT, untouched.mode) // nor is an untouched book given one
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, personaAvailability(untouched))
        assertEquals(CastStyle.PROSE, repo.cast(BookId("novel"))!!.style)
        assertFalse(read.any { it.first == "novel" })
    }

    @Test
    fun aUserLockSurvivesTheReanalysisThatFindsNoCast() = runTest {
        cachedByVersion2("notes")
        val major = repo.cast(BookId("notes"))!!.characters.first { it.name == "Major" }.id
        repo.setCharacterVoice(major, 5)

        backfill(testScheduler).run()

        val cast = repo.cast(BookId("notes"))!!
        assertEquals(PersonaAvailability.NO_DISTINCT_CAST, personaAvailability(cast)) // never inferred from a count
        val kept = cast.characters.single()
        assertEquals("Major", kept.name)
        assertEquals(5, kept.voiceId)
        assertTrue(kept.isUserLocked)
        assertEquals(VoiceCastMode.INHERIT, cast.mode)
    }

    // ---- v1.8.1: BookCastAnalyzer.VERSION 3 → 4 gives an imported Standard Ebooks play its cast ----

    @Test
    fun aMarkedPlayLeftWithoutACastByVersion3GetsOneWithoutANewImport() = runTest {
        val rows = (1..12).joinToString("") {
            """<tr><td epub:type="z3998:persona">${if (it % 2 == 0) "Hamlet" else "Horatio"}</td><td>Line $it, my lord.</td></tr>"""
        }
        val file = tmp.newFile("play.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("c0.xhtml"))
            zip.write("""<html xmlns:epub="http://www.idpf.org/2007/ops"><body><table>$rows</table></body></html>""".toByteArray())
        }
        add("play")
        books["play"] = book("play", chapters = 1)
        val entry = Chapter(0, "c0.xhtml", "C", 0, 0)
        plays["play"] = BookIndexer.chapterText(file, entry, BookLanguage.EN) to BookIndexer.dramaMarkup(file, entry, BookLanguage.EN)
        repo.writeAnalysis(BookId("play"), BookCastAnalysis.EMPTY, narratorVoice = 1)
        dao.setAnalysis("play", null, 7L, 3) // as the v1.8.0 analyzer left it: Persona greyed out

        assertEquals(1, backfill(testScheduler).run())

        val cast = repo.cast(BookId("play"))!!
        assertEquals(PersonaAvailability.CAST_AVAILABLE, personaAvailability(cast))
        assertEquals(CastStyle.DRAMA, cast.style)
        assertEquals(setOf("Hamlet", "Horatio"), cast.characters.map { it.name }.toSet())
    }
}
