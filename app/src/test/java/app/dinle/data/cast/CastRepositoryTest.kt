package app.dinle.data.cast

import app.dinle.core.cast.BookCastAnalysis
import app.dinle.core.cast.BookCastAnalyzer
import app.dinle.core.cast.CastStyle
import app.dinle.core.cast.DetectedCharacter
import app.dinle.core.cast.SpeakerSpan
import app.dinle.core.cast.VoiceAgeTone
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoiceGender
import app.dinle.core.cast.VoicedRange
import app.dinle.core.model.BookId
import app.dinle.core.model.SegmentRef
import app.dinle.data.db.CastRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastRepositoryTest {
    private val dao = FakeCastDao().apply { addBook("b") }
    private val repo = CastRepository(dao, clock = { 42L })
    private val book = BookId("b")

    private val analysis = BookCastAnalysis(
        style = CastStyle.DRAMA,
        characters = listOf(
            DetectedCharacter("hamlet", "Hamlet", emptySet(), VoiceGender.MALE, VoiceAgeTone.ADULT, 10),
            DetectedCharacter("ophelia", "Ophelia", emptySet(), VoiceGender.FEMALE, VoiceAgeTone.ADULT, 4),
            DetectedCharacter("ghost", "Ghost", emptySet(), VoiceGender.MALE, VoiceAgeTone.MATURE, 2),
        ),
        spans = listOf(
            SpeakerSpan(0, 0, 0, 7, "hamlet", isSpeakerCue = true),
            SpeakerSpan(0, 0, 8, 30, "hamlet"),
            SpeakerSpan(0, 3, 40, 60, "ophelia"),
            SpeakerSpan(1, 2, 5, 9, "ghost"),
        ),
    )

    private suspend fun idOf(name: String) = repo.cast(book)!!.characters.first { it.name == name }.id

    @Test
    fun anAnalysisIsWrittenWithVoicesSpansAndItsVersion() = runTest {
        repo.writeAnalysis(book, analysis, narratorVoice = 1)
        val cast = repo.cast(book)!!
        assertEquals(CastStyle.DRAMA, cast.style)
        assertTrue(cast.analyzed)
        assertEquals(listOf("Hamlet", "Ophelia", "Ghost"), cast.characters.map { it.name })
        assertEquals(listOf(8, 4, 9), cast.characters.map { it.voiceId })
        assertTrue(cast.characters.none { it.isUserLocked })
        assertEquals(4, dao.spans.size)
        assertEquals(42L, dao.bookCast("b")!!.castAnalyzedAt)
        assertEquals(BookCastAnalyzer.VERSION, dao.bookCast("b")!!.castAnalyzerVersion)
    }

    @Test
    fun playbackSeesWhoSpeaksWhereInWhichVoice() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        val cast = repo.playbackCast(book)!!
        assertEquals(VoiceCastMode.INHERIT, cast.mode)
        assertNull(cast.narratorVoice)
        assertEquals(listOf(VoicedRange(0, 7, 8, true), VoicedRange(8, 30, 8)), cast.ranges[SegmentRef(0, 0)])
        assertEquals(listOf(VoicedRange(5, 9, 9)), cast.ranges[SegmentRef(1, 2)])
    }

    @Test
    fun theSpeakerPillSeesWhichCharacterSpeaksInEachSentence() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        val hamlet = idOf("Hamlet")
        val speakers = repo.sentenceSpeakers(book)
        assertEquals(
            listOf(SentenceSpeaker(0, 7, hamlet, isCue = true), SentenceSpeaker(8, 30, hamlet, isCue = false)),
            speakers[SegmentRef(0, 0)],
        )
        assertEquals(listOf(SentenceSpeaker(40, 60, idOf("Ophelia"), false)), speakers[SegmentRef(0, 3)])
        assertTrue(repo.sentenceSpeakers(BookId("never-analysed")).isEmpty())
    }

    @Test
    fun aPickedVoiceLocksAndSurvivesReanalysis() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        val hamlet = idOf("Hamlet")
        repo.setCharacterVoice(hamlet, 6)
        repo.writeAnalysis(book, analysis.copy(characters = analysis.characters.map { if (it.key == "hamlet") it.copy(utteranceCount = 12) else it }), 1)
        val cast = repo.cast(book)!!
        val h = cast.characters.first { it.name == "Hamlet" }
        assertEquals(hamlet, h.id) // the same row: its id, and the spans, follow the lock
        assertEquals(6, h.voiceId)
        assertTrue(h.isUserLocked)
        assertEquals(12, h.utteranceCount)
        assertEquals(9, cast.characters.first { it.name == "Ghost" }.voiceId)
        assertTrue(dao.spans.filter { it.chapterIndex == 0 && it.sentenceIndex == 0 }.all { it.characterId == hamlet })
    }

    @Test
    fun reanalysisDropsCharactersThatAreGoneUnlessLocked() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        repo.setCharacterVoice(idOf("Ophelia"), 3)
        repo.writeAnalysis(book, BookCastAnalysis.EMPTY, 1)
        val cast = repo.cast(book)!!
        assertEquals(listOf("Ophelia"), cast.characters.map { it.name })
        assertEquals(0, cast.characters.single().utteranceCount)
        assertNull(cast.style)
        assertTrue(dao.spans.isEmpty())
    }

    @Test
    fun mergingMovesLinesAndNamesAndLocksTheTarget() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        val ghost = idOf("Ghost")
        val hamlet = idOf("Hamlet")
        repo.merge(book, fromId = ghost, intoId = hamlet)
        val cast = repo.cast(book)!!
        assertEquals(listOf("Hamlet", "Ophelia"), cast.characters.map { it.name })
        val h = cast.characters.first()
        assertEquals(12, h.utteranceCount)
        assertEquals(listOf("Ghost"), h.aliases)
        assertTrue(h.isUserLocked)
        assertTrue(dao.spans.none { it.characterId == ghost })
        // Re-analysis finds the ghost again: it joins Hamlet through the alias.
        repo.writeAnalysis(book, analysis, 1)
        assertEquals(listOf("Hamlet", "Ophelia"), repo.cast(book)!!.characters.map { it.name })
        assertEquals(hamlet, dao.spans.single { it.chapterIndex == 1 }.characterId)
    }

    @Test
    fun aNarratorLockIsOneRowAndCanBeCleared() = runTest {
        repo.setNarratorVoice(book, 6)
        repo.setNarratorVoice(book, 7)
        assertEquals(1, dao.characters.value.count { it.role == CastRole.NARRATOR })
        assertEquals(7, repo.cast(book)!!.narrator!!.voiceId)
        assertEquals(7, repo.playbackCast(book)!!.narratorVoice)
        assertEquals(7, repo.narratorLock(book))
        repo.setNarratorVoice(book, null)
        assertNull(repo.cast(book)!!.narrator)
    }

    @Test
    fun theNarratorLockSurvivesReanalysisAndIsNotACharacter() = runTest {
        repo.setNarratorVoice(book, 6)
        repo.writeAnalysis(book, analysis, 6)
        val cast = repo.cast(book)!!
        assertEquals(6, cast.narrator!!.voiceId)
        assertFalse(cast.characters.any { it.voiceId == 6 }) // auto-cast avoids the narrator's voice
    }

    @Test
    fun modeSkipReanalysisAndResetAreStored() = runTest {
        repo.writeAnalysis(book, analysis, 1)
        repo.setMode(book, VoiceCastMode.SINGLE_VOICE)
        repo.setSkipCues(book, true)
        assertEquals(VoiceCastMode.SINGLE_VOICE, repo.cast(book)!!.mode)
        assertEquals(true, repo.cast(book)!!.skipCues)

        repo.markForReanalysis(book)
        assertFalse(repo.cast(book)!!.analyzed)
        assertEquals(CastStyle.DRAMA, repo.cast(book)!!.style) // the old cast is shown until the new one is in
        assertEquals(listOf(book), repo.booksNeedingAnalysis())

        repo.setCharacterVoice(idOf("Hamlet"), 2)
        repo.reset(book)
        val cast = repo.cast(book)!!
        assertEquals(VoiceCastMode.INHERIT, cast.mode)
        assertNull(cast.skipCues)
        assertTrue(cast.characters.isEmpty())
        assertTrue(dao.spans.isEmpty())
        assertFalse(cast.analyzed)
    }

    @Test
    fun everyWriteMovesTheGeneration() = runTest {
        val g = repo.generation
        repo.writeAnalysis(book, analysis, 1)
        repo.setMode(book, VoiceCastMode.MULTI_VOICE)
        repo.setSkipCues(book, null)
        repo.setNarratorVoice(book, 1)
        repo.setCharacterVoice(idOf("Ghost"), 2)
        assertEquals(g + 5, repo.generation)
    }

    @Test
    fun theObservedCastFollowsWrites() = runTest {
        assertTrue(repo.observe(book).first()!!.characters.isEmpty())
        repo.writeAnalysis(book, analysis, 1)
        assertEquals(3, repo.observe(book).first()!!.characters.size)
        assertNull(repo.observe(BookId("missing")).first())
    }

    @Test
    fun aPendingBookIsNotAnalysed() = runTest {
        dao.addBook("p", epubMissing = true)
        assertEquals(listOf(book), repo.booksNeedingAnalysis())
    }

    @Test
    fun stampChangesWhenTheBookRowDoes() = runTest {
        val before = repo.stamp(book)
        repo.writeAnalysis(book, analysis, 1)
        assertTrue(before != repo.stamp(book))
    }

    /** On-device: a default voice changed after the analysis left Dorian in the narrator's voice. */
    @Test
    fun aCharacterHoldingTheNarratorsVoiceIsCastAgainAndLocksStay() = runTest {
        repo.writeAnalysis(book, analysis, narratorVoice = 1)
        val hamletVoice = repo.cast(book)!!.characters.first { it.name == "Hamlet" }.voiceId!!
        repo.setCharacterVoice(idOf("Ghost"), hamletVoice) // the user's own choice may share it
        val before = repo.generation
        assertTrue(repo.ensureNarratorFree(book, defaultVoice = hamletVoice))
        val cast = repo.cast(book)!!
        val hamlet = cast.characters.first { it.name == "Hamlet" }
        assertTrue(hamlet.voiceId != hamletVoice)
        assertFalse(hamlet.isUserLocked)
        assertEquals(hamletVoice, cast.characters.first { it.name == "Ghost" }.voiceId)
        assertEquals(4, cast.characters.first { it.name == "Ophelia" }.voiceId) // untouched
        assertTrue(repo.generation > before)
        assertFalse(repo.ensureNarratorFree(book, defaultVoice = hamletVoice)) // nothing left to free
    }

    @Test
    fun aNarratorLockIsTheVoiceToFreeNotTheDefault() = runTest {
        repo.writeAnalysis(book, analysis, narratorVoice = 1)
        repo.setNarratorVoice(book, 8) // Hamlet's voice
        assertTrue(repo.ensureNarratorFree(book, defaultVoice = 1))
        assertTrue(repo.cast(book)!!.characters.none { it.voiceId == 8 })
    }
}
