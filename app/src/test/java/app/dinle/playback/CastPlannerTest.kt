package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.cast.VoicedRange
import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.SegmentRef
import app.dinle.core.text.PronunciationReplacer
import app.dinle.core.text.PronunciationRule
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.CastStamp
import app.dinle.data.cast.PlaybackCast
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CastPlannerTest {
    private val chapter = BookIndexer.assemble(
        0,
        listOf(
            RawBlock(BlockKind.PARAGRAPH, "“Come in, Dr. Watson,” said Holmes."),
            RawBlock(BlockKind.PARAGRAPH, "HAMLET. To be, or not to be."),
            RawBlock(BlockKind.PARAGRAPH, "The fog lay thick over the street."),
            RawBlock(BlockKind.PARAGRAPH, "OPHELIA."),
            RawBlock(BlockKind.PARAGRAPH, "Good my lord."),
            RawBlock(BlockKind.PARAGRAPH, "FIRST CLOWN. Is she to be buried?"),
            RawBlock(BlockKind.PARAGRAPH, "KING HENRY V. [Aside.] Once more."),
            // Hamlet I.iii, as one verse line per block: the cue shares the segment with Ophelia's words.
            RawBlock(BlockKind.PARAGRAPH, "OPHELIA. No more but so?"),
            RawBlock(BlockKind.PARAGRAPH, "OPHELIA. I shall th’effect of this good lesson keep"),
        ),
        BookLanguage.EN,
    )
    private val book = Book(BookId("0123456789abcdef"), "B", null, BookLanguage.EN, listOf(Chapter(0, "c", "C", chapter.text.length, 0)), null, 1)

    private fun range(part: String, voice: Int, cue: Boolean = false): VoicedRange {
        val s = chapter.text.indexOf(part)
        return VoicedRange(s, s + part.length, voice, cue)
    }

    /** [part] where it starts at the first occurrence of [anchor] (a cue that also appears earlier). */
    private fun rangeAfter(anchor: String, part: String, voice: Int, cue: Boolean = false): VoicedRange {
        val s = chapter.text.indexOf(anchor)
        return VoicedRange(s, s + part.length, voice, cue)
    }

    private val quote = range("“Come in, Dr. Watson,”", 7)
    private val ranges = mapOf(
        SegmentRef(0, 0) to listOf(quote),
        SegmentRef(0, 1) to listOf(range("HAMLET.", 9, cue = true), range("To be, or not to be.", 9)),
        // A cue standing alone in its own sentence, then the speech in the next one.
        SegmentRef(0, 3) to listOf(range("OPHELIA.", 4, cue = true)),
        SegmentRef(0, 4) to listOf(range("Good my lord.", 4)),
    ) + listOf(
        range("FIRST CLOWN.", 8, cue = true), range("Is she to be buried?", 8),
        // The aside is the narrator's, so when it shares a sentence with the cue they merge into one narrator slice.
        range("KING HENRY V.", 9, cue = true), range("Once more.", 9),
        rangeAfter("OPHELIA. No", "OPHELIA.", 4, cue = true), range("No more but so?", 4),
        rangeAfter("OPHELIA. I shall", "OPHELIA.", 4, cue = true), range("I shall th’effect of this good lesson keep", 4),
    ).groupBy { SegmentRef(0, chapter.segmentIndexAt(it.start)) }

    private fun segmentOf(part: String): Int = chapter.segmentIndexAt(chapter.text.indexOf(part))

    private var cast: PlaybackCast? = PlaybackCast(VoiceCastMode.INHERIT, null, null, ranges)
    private var defaults = CastDefaults(VoiceCastMode.MULTI_VOICE, skipCues = false)
    private var generation = 0L
    private var stamp = CastStamp("INHERIT", null, 1, 1L)
    private var loads = 0
    private val loadedWith = mutableListOf<Int>()
    private var speech: SpeechPrep = SpeechPrep.STORED

    private fun planner() = CastPlanner(
        load = { _, narrator -> loads++; loadedWith += narrator; cast },
        stamp = { stamp },
        generation = { generation },
        defaults = { defaults },
        speech = speech,
    )

    private fun segmentAt(i: Int) = chapter.segments[i]

    private suspend fun CastPlanner.planOf(i: Int, kind: EngineKind = EngineKind.QUALITY, narrator: Int = 1) =
        plan(CastRequest(book, chapter, SegmentRef(0, i), segmentAt(i), kind, narrator))

    @Test
    fun aQuoteAndItsNarrationAreTwoVoices() = runTest {
        val spans = planner().planOf(0)!!
        assertEquals(listOf(7, 1), spans.map { it.voiceId })
        assertEquals("\"Come in, Doctor Watson.\"", spans[0].text) // normalized; a speech ending on a comma is closed (fix 7)
        assertEquals("said Holmes.", spans[1].text)
    }

    @Test
    fun aSentenceNobodySpeaksInTakesTheSingleVoicePath() = runTest {
        assertNull(planner().planOf(2))
    }

    @Test
    fun ecoAlwaysTakesTheSingleVoicePath() = runTest {
        assertNull(planner().planOf(0, kind = EngineKind.ECO))
    }

    @Test
    fun singleVoiceModeOnTheBookOrByDefaultTakesTheSingleVoicePath() = runTest {
        cast = cast!!.copy(mode = VoiceCastMode.SINGLE_VOICE)
        assertNull(planner().planOf(0))
        cast = cast!!.copy(mode = VoiceCastMode.INHERIT)
        defaults = defaults.copy(mode = VoiceCastMode.SINGLE_VOICE)
        assertNull(planner().planOf(0))
        cast = cast!!.copy(mode = VoiceCastMode.MULTI_VOICE)
        assertTrue(planner().planOf(0)!!.isNotEmpty()) // the book's own choice wins over the default
    }

    @Test
    fun aBookWithNoCastRowTakesTheSingleVoicePath() = runTest {
        cast = null
        assertNull(planner().planOf(0))
    }

    @Test
    fun aSpokenCueIsReadByTheNarrator() = runTest {
        val spans = planner().planOf(1)!!
        assertEquals(listOf(SpeechSpan("Hamlet.", 1, isSpeakerCue = true, pauseAfter = true), SpeechSpan("To be, or not to be.", 9, pauseAfter = true)), spans)
    }

    /** Spec §2.6: a spoken cue is announced by the narrator, never in the voice of the character it names. */
    @Test
    fun aSpokenCueTakesTheNarratorVoiceNotTheCharacters() = runTest {
        val spans = planner().planOf(1)!!
        val cue = spans.single { it.isSpeakerCue }
        assertEquals(1, cue.voiceId) // the narrator (request.narratorVoice)
        assertTrue(spans.filterNot { it.isSpeakerCue }.all { it.voiceId == 9 }) // then Hamlet's voice for the line
    }

    @Test
    fun aSpokenCueFollowsANarratorLock() = runTest {
        cast = cast!!.copy(narratorVoice = 6)
        assertEquals(
            listOf(SpeechSpan("Hamlet.", 6, isSpeakerCue = true, pauseAfter = true), SpeechSpan("To be, or not to be.", 9, pauseAfter = true)),
            planner().planOf(1),
        )
    }

    @Test
    fun aCueStandingAloneIsReadByTheNarratorAndTheNextSentenceByTheCharacter() = runTest {
        cast = cast!!.copy(narratorVoice = 6)
        assertEquals(listOf(SpeechSpan("Ophelia.", 6, isSpeakerCue = true, pauseAfter = true)), planner().planOf(3))
        assertEquals(listOf(SpeechSpan("Good my lord.", 4, pauseAfter = true)), planner().planOf(4))
    }

    @Test
    fun aSkippedCueStandingAloneLeavesASilentSentence() = runTest {
        defaults = defaults.copy(skipCues = true)
        assertEquals(emptyList<SpeechSpan>(), planner().planOf(3))
    }

    /** On-device (Hamlet): the narrator spelled "KING." letter by letter. */
    @Test
    fun aCueInCapitalsIsSaidAsAWordAndThePageIsUntouched() = runTest {
        val before = chapter.text
        val spans = (setOf(segmentOf("FIRST CLOWN."), segmentOf("Is she"))).flatMap { planner().planOf(it)!! }
        assertEquals(listOf(SpeechSpan("First Clown.", 1, isSpeakerCue = true, pauseAfter = true), SpeechSpan("Is she to be buried?", 8, pauseAfter = true)), spans)
        assertEquals(before, chapter.text)
        assertTrue(chapter.text.contains("FIRST CLOWN."))
    }

    /** On-device (Hamlet I.iii): both lines right after "OPHELIA." came out hurried. */
    @Test
    fun ophelias_noMoreButSo_isItsOwnSentenceAfterAPausedCue() = runTest {
        val i = segmentOf("OPHELIA. No more")
        assertEquals("OPHELIA. No more but so?", chapter.text.substring(segmentAt(i).start, segmentAt(i).end))
        val spans = planner().planOf(i)!!
        assertEquals(
            listOf(SpeechSpan("Ophelia.", 1, isSpeakerCue = true, pauseAfter = true), SpeechSpan("No more but so?", 4, pauseAfter = true)),
            spans,
        )
    }

    @Test
    fun ophelias_verseLineEndingInKeep_isClosedWithAPeriodForTheEngineOnly() = runTest {
        val before = chapter.text
        val i = segmentOf("OPHELIA. I shall")
        val spans = planner().planOf(i)!!
        assertEquals(SpeechSpan("Ophelia.", 1, isSpeakerCue = true, pauseAfter = true), spans[0])
        assertEquals(SpeechSpan("I shall th'effect of this good lesson keep.", 4), spans[1])
        // The page and its offsets are untouched: the line still ends on "keep" there.
        assertEquals(before, chapter.text)
        assertTrue(chapter.text.substring(segmentAt(i).start, segmentAt(i).end).endsWith("lesson keep"))
    }

    @Test
    fun narrationIsNeverGivenAClosingPeriod() = runTest {
        val spans = planner().planOf(0)!!
        assertEquals("said Holmes.", spans[1].text)
        assertTrue(spans.none { it.text.endsWith(",.") })
    }

    @Test
    fun aCueMergedWithAnAsideIsStillSaidAsWordsAndKeepsItsRomanNumeral() = runTest {
        val spans = (setOf(segmentOf("KING HENRY"), segmentOf("Once more"))).flatMap { planner().planOf(it)!! }
        assertEquals(1, spans[0].voiceId)
        assertTrue(spans[0].text, spans[0].text.startsWith("King Henry V"))
        assertEquals(SpeechSpan("Once more.", 9, pauseAfter = true), spans.last())
    }

    @Test
    fun aSkippedCueIsNotRead() = runTest {
        defaults = defaults.copy(skipCues = true)
        assertEquals(listOf(SpeechSpan("To be, or not to be.", 9, pauseAfter = true)), planner().planOf(1))
        defaults = defaults.copy(skipCues = false)
        cast = cast!!.copy(skipCues = true) // the book's own setting wins
        assertEquals(listOf(SpeechSpan("To be, or not to be.", 9, pauseAfter = true)), planner().planOf(1))
    }

    @Test
    fun aNarratorLockVoicesEveryNarratedPartAndWholeNarratedSentences() = runTest {
        cast = cast!!.copy(narratorVoice = 6)
        assertEquals(listOf(7, 6), planner().planOf(0)!!.map { it.voiceId })
        assertEquals(listOf(SpeechSpan("The fog lay thick over the street.", 6)), planner().planOf(2))
    }

    @Test
    fun aNarratorLockEqualToTheDefaultKeepsTheSingleVoicePath() = runTest {
        cast = cast!!.copy(narratorVoice = 1)
        assertNull(planner().planOf(2))
    }

    @Test
    fun pronunciationRulesApplyToEachSpeakersPart() = runTest {
        val replacer = PronunciationReplacer(listOf(PronunciationRule("Holmes", "Hoamz", caseSensitive = false, isBookScoped = true)), BookLanguage.EN)
        speech = SpeechPrep.pronounced { replacer }
        val spans = planner().planOf(0)!!
        assertEquals("said Hoamz.", spans[1].text)
    }

    @Test
    fun partsWithNothingToSayAreDropped() = runTest {
        val dashText = chapter.text.indexOf("“Come")
        cast = cast!!.copy(ranges = mapOf(SegmentRef(0, 0) to listOf(VoicedRange(dashText, dashText + 1, 7))))
        val spans = planner().planOf(0)!!
        assertEquals(listOf(1), spans.map { it.voiceId }) // the lone quote mark had no word in it
    }

    @Test
    fun theCastIsLoadedOnceUntilAWriteOrARunStartSeesAChange() = runTest {
        val p = planner()
        p.planOf(0)
        p.planOf(1)
        assertEquals(1, loads)
        p.runStarted()
        p.planOf(0)
        assertEquals(1, loads) // same stamp: kept
        stamp = stamp.copy(version = 0)
        p.runStarted()
        p.planOf(0)
        assertEquals(2, loads) // restored or re-indexed meanwhile
        generation++
        p.planOf(0)
        assertEquals(3, loads) // a write through the repository
        p.invalidate()
        p.planOf(0)
        assertEquals(4, loads)
    }

    /** A new default voice is a new narrator: the cast is read again with it (CastRepository frees that voice). */
    @Test
    fun aNewDefaultNarratorVoiceReloadsTheCastWithIt() = runTest {
        val p = planner()
        p.planOf(0, narrator = 1)
        p.planOf(0, narrator = 1)
        p.planOf(0, narrator = 9)
        assertEquals(listOf(1, 9), loadedWith)
    }

    @Test
    fun aWriteMadeWhileLoadingDoesNotForceASecondLoad() = runTest {
        val p = CastPlanner(
            load = { _, _ -> loads++; generation++; cast }, // ensureNarratorFree re-cast someone
            stamp = { stamp },
            generation = { generation },
            defaults = { defaults },
            speech = speech,
        )
        p.planOf(0)
        p.planOf(1)
        assertEquals(1, loads)
    }

    // ---- Spec v3 A3: the narration a run is really heard in (runtime state; nothing is written) ----

    @Test
    fun aMultiVoiceBookOnQualityIsHeardInManyVoices() = runTest {
        cast = cast!!.copy(mode = VoiceCastMode.MULTI_VOICE)
        assertEquals(VoiceCastMode.MULTI_VOICE, planner().narration(book, EngineKind.QUALITY, 1))
    }

    @Test
    fun ecoIsAlwaysHeardInOneVoiceAndLeavesTheCastUnread() = runTest {
        cast = cast!!.copy(mode = VoiceCastMode.MULTI_VOICE)
        assertEquals(VoiceCastMode.SINGLE_VOICE, planner().narration(book, EngineKind.ECO, 1))
        assertEquals(0, loads)
    }

    @Test
    fun inheritFollowsTheDefaultWhichIsNowSingleVoice() = runTest {
        cast = cast!!.copy(mode = VoiceCastMode.INHERIT)
        defaults = defaults.copy(mode = VoiceCastMode.SINGLE_VOICE)
        assertEquals(VoiceCastMode.SINGLE_VOICE, planner().narration(book, EngineKind.QUALITY, 1))
        defaults = defaults.copy(mode = VoiceCastMode.MULTI_VOICE)
        assertEquals(VoiceCastMode.MULTI_VOICE, planner().narration(book, EngineKind.QUALITY, 1))
    }

    @Test
    fun aBookWithNoCastOrNobodyToVoiceIsHeardInOneVoice() = runTest {
        cast = null
        assertEquals(VoiceCastMode.SINGLE_VOICE, planner().narration(book, EngineKind.QUALITY, 1))
        cast = PlaybackCast(VoiceCastMode.MULTI_VOICE, null, narratorVoice = 3, ranges = emptyMap())
        assertEquals(VoiceCastMode.SINGLE_VOICE, planner().narration(book, EngineKind.QUALITY, 1))
    }

    // ---- v1.7.1 comma clauses per span -----------------------------------------------------------------------------

    private val longLine = "“I have been waiting for you all morning, and you never even bothered to call me,”"
    private val breathing = BookIndexer.assemble(
        0,
        listOf(
            RawBlock(BlockKind.PARAGRAPH, "$longLine she said quietly to the old man."),
            RawBlock(BlockKind.PARAGRAPH, "The old house — built long before the war — stood silent on the hill, and nobody ever went near it."),
            RawBlock(BlockKind.PARAGRAPH, "And then it started, like a guilty thing upon a fearful summons."),
        ),
        BookLanguage.EN,
    )
    private val breathingBook =
        Book(BookId("fedcba9876543210"), "B", null, BookLanguage.EN, listOf(Chapter(0, "c", "C", breathing.text.length, 0)), null, 1)

    private fun whole(segment: Int, voice: Int): VoicedRange =
        breathing.segments[segment].let { VoicedRange(it.start, it.end, voice, false) }

    private suspend fun breathingPlan(segment: Int, ranges: List<VoicedRange>, narratorLock: Int? = null): List<SpeechSpan>? {
        val planner = CastPlanner(
            load = { _, _ -> PlaybackCast(VoiceCastMode.MULTI_VOICE, null, narratorLock, mapOf(SegmentRef(0, segment) to ranges)) },
            stamp = { stamp },
            generation = { 0L },
            defaults = { defaults },
            speech = speech,
        )
        return planner.plan(CastRequest(breathingBook, breathing, SegmentRef(0, segment), breathing.segments[segment], EngineKind.QUALITY, 1))
    }

    @Test
    fun aLongLineCarriesItsCommaClausesAndOnlyTheLastIsClosedLikeALine() = runTest {
        val start = breathing.text.indexOf(longLine)
        val spans = breathingPlan(0, listOf(VoicedRange(start, start + longLine.length, 7, false)))!!
        assertEquals(listOf(7, 1), spans.map { it.voiceId })
        assertEquals("\"I have been waiting for you all morning, and you never even bothered to call me.\"", spans[0].text)
        assertEquals(
            listOf("\"I have been waiting for you all morning,", "and you never even bothered to call me.\""),
            spans[0].clauses,
        )
        // The comma that ends the line is the span's boundary, never a breath; the short narration reads in one piece.
        assertEquals(emptyList<String>(), spans[1].clauses)
    }

    @Test
    fun clausesArePlannedOnDisplayTextSoAnAsideDashIsNoBreath() = runTest {
        val span = breathingPlan(1, listOf(whole(1, 5)))!!.single()
        // One real comma, one breath: the dashes became commas in the engine string only.
        assertEquals(
            listOf("The old house, built long before the war, stood silent on the hill,", "and nobody ever went near it."),
            span.clauses,
        )
    }

    @Test
    fun aNarratorLockedSentenceBreathesLikeSona() = runTest {
        val span = breathingPlan(2, emptyList(), narratorLock = 3)!!.single()
        assertEquals(3, span.voiceId)
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summons."), span.clauses)
    }

    @Test
    fun pronunciationRulesApplyToEachClause() = runTest {
        val replacer = PronunciationReplacer(listOf(PronunciationRule("summons", "summonses", caseSensitive = false, isBookScoped = true)), BookLanguage.EN)
        speech = SpeechPrep.pronounced { replacer }
        val span = breathingPlan(2, listOf(whole(2, 4)))!!.single()
        assertEquals(listOf("And then it started,", "like a guilty thing upon a fearful summonses."), span.clauses)
    }
}
