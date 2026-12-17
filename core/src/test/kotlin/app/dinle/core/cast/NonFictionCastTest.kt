package app.dinle.core.cast

import app.dinle.core.cast.CastFixtures.analyze
import app.dinle.core.cast.CastFixtures.chapter
import app.dinle.core.cast.CastFixtures.hamletLines
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.7.1 device fix: a 39-page lecture-notes PDF (Reading Skills I) came back as a PROSE cast of "American", "Major"
 * and "Trevor", three lines each. Study notes and other non-fiction must end with no cast (Persona state 3), while
 * real stories, sparse novels and plays keep theirs.
 */
class NonFictionCastTest {
    // ---- non-fiction: no cast ----

    @Test
    fun englishLectureNotesHaveNoCast() {
        val notes = StudyNotesFixtures.englishLectureNotes()
        assertTrue("fixture is device-sized", StudyNotesFixtures.wordCount(notes) >= 12_000)
        val result = BookCastAnalyzer.analyze(BookLanguage.EN, notes)
        assertNull(result.characters.map { it.canonicalName }.toString(), result.style)
        assertTrue(result.characters.isEmpty())
        assertTrue(result.spans.isEmpty())
    }

    @Test
    fun turkishLectureNotesHaveNoCast() {
        val result = BookCastAnalyzer.analyze(BookLanguage.TR, StudyNotesFixtures.turkishLectureNotes())
        assertNull(result.characters.map { it.canonicalName }.toString(), result.style)
        assertTrue(result.characters.isEmpty())
    }

    @Test
    fun aShortHandoutWithAFewAttributedQuotesHasNoCast() {
        // One page: dense enough per word, but no two speakers ever take turns.
        val handout = chapter(
            0, BookLanguage.EN,
            "Week 9: In Another Country",
            "Source: Ernest Hemingway, “In Another Country” (1927).",
            "In the hospital scenes “Speak grammatically!” said the Major, insisting on discipline after everything is lost.",
            "Grief breaks his formal manner. Later “A man must not marry,” the Major said angrily, and walked to the window.",
            "At the last session “I am utterly unable to resign myself,” said the Major quietly, looking at the street.",
            "Question 1: What does the Major's insistence on grammar reveal about him?",
        )
        assertEquals(BookCastAnalysis.EMPTY, analyze(BookLanguage.EN, handout))
    }

    @Test
    fun capitalisedStudyLabelsAreNotPlayCues() {
        val week = listOf(
            "SUMMARY: The story follows a couple waiting for a train.",
            "THEME: Silence and pressure in a relationship.",
            "SOURCE: Ernest Hemingway, 1927.",
            "NOTE: Read the story twice before class.",
        )
        val notes = (0 until 4).map { c -> chapter(c, BookLanguage.EN, *(week + week + week + week).toTypedArray()) }
        assertEquals(BookCastAnalysis.EMPTY, BookCastAnalyzer.analyze(BookLanguage.EN, notes))
        val turkish = listOf("ÖZET: Roman bir köyde geçer.", "TEMA: Toprak ve adalet.", "KAYNAK: Yaşar Kemal.", "NOT: Ödevi okuyun.")
        val tr = (0 until 4).map { c -> chapter(c, BookLanguage.TR, *(turkish + turkish + turkish + turkish).toTypedArray()) }
        assertEquals(BookCastAnalysis.EMPTY, BookCastAnalyzer.analyze(BookLanguage.TR, tr))
    }

    // ---- fiction and plays: the cast stays ----

    @Test
    fun aShortStoryWithMajorAndTrevorKeepsBoth() {
        val story = StudyNotesFixtures.majorAndTrevorStory()
        val result = analyze(BookLanguage.EN, story)
        assertEquals(CastStyle.PROSE, result.style)
        val names = result.characters.flatMap { it.aliases + it.key }
        assertTrue(names.toString(), "trevor" in names)
        assertTrue(names.toString(), names.any { it == "major" || it == "major brown" })
    }

    @Test
    fun aSparseLiteraryNovelKeepsItsCast() {
        val novel = StudyNotesFixtures.sparseLiteraryNovel()
        val result = BookCastAnalyzer.analyze(BookLanguage.EN, novel)
        assertEquals(CastStyle.PROSE, result.style)
        assertEquals(setOf("raskolnikov", "sonia"), result.characters.map { it.key }.toSet())
        assertEquals(16, result.characters.first { it.key == "sonia" }.utteranceCount)
    }

    @Test
    fun playsStayDrama() {
        val hamlet = (0 until 4).map { chapter(it, BookLanguage.EN, *hamletLines) }
        assertEquals(CastStyle.DRAMA, BookCastAnalyzer.analyze(BookLanguage.EN, hamlet).style)
        val speeches = listOf(
            "İSMAİL: Nereye gidiyorsun?", "AYŞE: Çarşıya gidiyorum.", "İSMAİL: Ben de geleyim mi?", "AYŞE: Gel, yalnız kalmayalım.",
            "İSMAİL: Hava çok soğuk.", "AYŞE: Paltonu giy öyleyse.", "İSMAİL: Giydim zaten.", "AYŞE: Ellerin buz gibi.",
            "İSMAİL: Eldivenlerimi unuttum.", "AYŞE: Benimkini al.", "İSMAİL: Sağ ol.", "AYŞE: Haydi, geç kalıyoruz.",
        )
        val play = chapter(0, BookLanguage.TR, "# BİRİNCİ PERDE", *speeches.toTypedArray())
        assertEquals(CastStyle.DRAMA, analyze(BookLanguage.TR, play).style)
    }

    @Test
    fun aDemonymSpeakerIsLeftToTheNarratorWhileTheOthersSpeak() {
        // "the American" of Hemingway's story is a demonym, so its lines go to the narrator; the girl still speaks.
        val story = chapter(
            0, BookLanguage.EN,
            "“What should we drink?” Jig asked.",
            "“It's pretty hot,” said the American.",
            "“Let's drink beer,” said Jig.",
            "“Dos cervezas,” said the American into the curtain.",
            "“They look like white elephants,” said Jig.",
        )
        val result = analyze(BookLanguage.EN, story)
        assertFalse(result.characters.any { it.key == "american" })
        assertEquals(listOf("jig"), result.characters.map { it.key })
    }

    // ---- layer 3: the conversation gate, with its exact boundary ----

    private fun evidence(language: BookLanguage, chapters: List<ChapterText>): ProseEvidence =
        ProseScanner(language).apply { chapters.forEach { scan(it.withLineBreaksAsSpaces()) } }.evidence

    @Test
    fun lectureNotesHaveAttributionsButNoConversation() {
        val e = evidence(BookLanguage.EN, StudyNotesFixtures.englishLectureNotes())
        assertEquals(9, e.attributed) // what the old absolute floor of 3 saw: enough for a cast
        assertEquals(0, e.exchanges)
        assertEquals(0, e.turns) // 12,567 words need ceil(12,567 / 2,000) = 7
        assertTrue(e.words >= 12_000)
        assertFalse(BookCastAnalyzer.hasConversation(e))
    }

    @Test
    fun aSparseNovelClearsTheDensityFloorWithRoomToSpare() {
        val e = evidence(BookLanguage.EN, StudyNotesFixtures.sparseLiteraryNovel())
        assertEquals(32, e.turns)
        assertTrue(e.exchanges >= 8)
        // 32 turns in about 35,000 words: about 9 per 10,000 against a floor of 5 (one 4-line scene per 4,400 words).
        val per10k = e.turns * 10_000.0 / e.words
        assertTrue(e.toString(), per10k in 9.0..10.0)
        assertTrue(BookCastAnalyzer.hasConversation(e))
    }

    @Test
    fun theDensityFloorIsOneTurnPerTwoThousandWords() {
        val floor = BookCastAnalyzer.MIN_TURNS_PER_10K_WORDS
        assertEquals(5, floor)
        assertTrue(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 3, exchanges = 1, turns = 7, words = 14_000)))
        assertFalse(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 3, exchanges = 1, turns = 6, words = 14_000)))
        assertTrue(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 3, exchanges = 1, turns = 1, words = 2_000)))
        assertFalse(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 3, exchanges = 1, turns = 1, words = 2_001)))
        // Each other gate holds on its own.
        assertFalse(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 2, exchanges = 5, turns = 50, words = 1_000)))
        assertFalse(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 9, exchanges = 0, turns = 50, words = 1_000)))
        // A long book does not overflow the comparison.
        assertTrue(BookCastAnalyzer.hasConversation(ProseEvidence(attributed = 900, exchanges = 400, turns = 1_000_000, words = 2_000_000_000)))
    }

    @Test
    fun quotesInsideAnalyticalParagraphsAreNeitherTurnsNorExchanges() {
        // Two adjacent paragraphs quoting two different characters: an argument about a story, not a conversation.
        val notes = chapter(
            0, BookLanguage.EN,
            "Their talk circles the operation. Later “It's really an awfully simple operation,” said the American to her.",
            "The girl's reply is bitter. Looking at the hills “They look like white elephants,” said Jig, and he does not answer.",
        )
        val e = evidence(BookLanguage.EN, listOf(notes))
        assertEquals(2, e.attributed)
        assertEquals(0, e.turns)
        assertEquals(0, e.exchanges)
    }

    // ---- layer 1: demonyms and labels are not names ----

    @Test
    fun demonymsAndLabelsAreRejectedWhilePeopleAndRanksAreAccepted() {
        val en = ProseScanner(BookLanguage.EN).apply {
            scan(
                chapter(
                    0, BookLanguage.EN,
                    "The first American writer and a British critic met a Victorian poet while Trevor, Major Brown, Doctor Watson and Elizabeth watched the Theme of the Week unfold.",
                ),
            )
        }
        listOf("american", "british", "victorian", "theme", "week").forEach { assertFalse(it, en.acceptsName(it)) }
        listOf("trevor", "major", "major brown", "elizabeth", "captain", "doctor").forEach { assertTrue(it, en.acceptsName(it)) }
        val tr = ProseScanner(BookLanguage.TR).apply {
            scan(chapter(0, BookLanguage.TR, "Bu ders Türk ve Fransız romanını, Osmanlı dönemini ve Yusuf ile Memed adlı kahramanları anlatır."))
        }
        listOf("türk", "fransız", "osmanlı", "özet", "not").forEach { assertFalse(it, tr.acceptsName(it)) }
        listOf("yusuf", "memed").forEach { assertTrue(it, tr.acceptsName(it)) }
    }

    @Test
    fun onlyAWholeNameOfNonPersonWordsIsRefused() {
        assertTrue(CastLexicon.isNonPersonName(listOf("american")))
        assertFalse(CastLexicon.isNonPersonName(listOf("roman", "polanski")))
        assertFalse(CastLexicon.isNonPersonName(listOf("christian")))
        assertFalse(CastLexicon.isNonPersonName(emptyList()))
        assertTrue(CastLexicon.isNonPersonName(listOf("week", "one")))
    }

    // ---- layer 2: titles, terms and citations are not speech ----

    private fun quoted(line: String, language: BookLanguage = BookLanguage.EN): List<String> {
        val ch = chapter(0, language, line)
        val b = ch.blocks.single()
        return ProseScanner(language).findQuotes(ch.text, b.start, b.end, useSingle = false).map { ch.text.substring(it.start, it.end) }
    }

    @Test
    fun titlesTermsAndCitationsAreNotSpeech() {
        assertEquals(emptyList<String>(), quoted("Read the story “The Lottery” before class."))
        assertEquals(emptyList<String>(), quoted("In “Hills Like White Elephants” the couple never name the operation."))
        assertEquals(emptyList<String>(), quoted("Source: Kate Chopin, “The Story of an Hour” (1894)."))
        assertEquals(emptyList<String>(), quoted("She is confined by the “rest cure” her husband prescribes."))
        assertEquals(emptyList<String>(), quoted("Irving is known as the “first American man of letters” today."))
        assertEquals(emptyList<String>(), quoted("Her “monstrous joy” is the story's central irony."))
        assertEquals(emptyList<String>(), quoted("“Nada” is repeated until the prayer collapses."))
        assertEquals(emptyList<String>(), quoted("Kaynak: Sabahattin Ali, «Kuyucaklı Yusuf» adlı roman.", BookLanguage.TR))
        assertEquals(emptyList<String>(), quoted("Eser «Türk romanının dönüm noktası» olarak anılır.", BookLanguage.TR))
    }

    @Test
    fun spokenLinesStaySpeech() {
        assertEquals(listOf("“Speak grammatically!”"), quoted("“Speak grammatically!” said the Major."))
        assertEquals(listOf("“Perhaps,”"), quoted("“Perhaps,” said Darcy."))
        assertEquals(listOf("“Yes”"), quoted("“Yes” he said, and left the room."))
        assertEquals(listOf("“Come here”"), quoted("Then she whispered “Come here” and waited."))
        assertEquals(listOf("“Come here!”"), quoted("He called “Come here!” across the yard."))
        assertEquals(listOf("«Gel»"), quoted("Ali «Gel» dedi.", BookLanguage.TR))
        assertEquals(listOf("«Görüşürüz,»"), quoted("«Görüşürüz,» dedi Ayşe.", BookLanguage.TR))
    }
}
