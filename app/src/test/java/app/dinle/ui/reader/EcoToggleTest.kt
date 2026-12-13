package app.dinle.ui.reader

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
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.CastStamp
import app.dinle.data.cast.PlaybackCast
import app.dinle.playback.CastDefaults
import app.dinle.playback.CastPlanner
import app.dinle.playback.CastRequest
import app.dinle.playback.SpeechPrep
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.6.1: the listen bar's one-tap Eco switch. */
class EcoToggleTest {

    @Test
    fun shownOnlyWhenBothEnginesHaveAVoice() {
        EngineKind.entries.forEach { engine ->
            assertNull(EcoToggle.state(engine, qualityInstalled = true, ecoInstalled = false))
            assertNull(EcoToggle.state(engine, qualityInstalled = false, ecoInstalled = true))
            assertNull(EcoToggle.state(engine, qualityInstalled = false, ecoInstalled = false))
        }
        assertEquals(EcoToggleState(on = false), EcoToggle.state(EngineKind.QUALITY, qualityInstalled = true, ecoInstalled = true))
        assertEquals(EcoToggleState(on = true), EcoToggle.state(EngineKind.ECO, qualityInstalled = true, ecoInstalled = true))
    }

    @Test
    fun oneTapFlipsTheEngineAndASecondTapComesBack() {
        assertEquals(EngineKind.ECO, EcoToggle.next(EngineKind.QUALITY))
        assertEquals(EngineKind.QUALITY, EcoToggle.next(EngineKind.ECO))
        EngineKind.entries.forEach { assertEquals(it, EcoToggle.next(EcoToggle.next(it))) }
    }

    /** Off → on → off, as the switch shows it after each tap. */
    @Test
    fun theSwitchFollowsTheEngine() {
        var engine = EngineKind.QUALITY
        val seen = mutableListOf<Boolean>()
        repeat(3) {
            seen += EcoToggle.state(engine, qualityInstalled = true, ecoInstalled = true)!!.on
            engine = EcoToggle.next(engine)
        }
        assertEquals(listOf(false, true, false), seen)
    }

    // A book whose saved cast is multi-voice: Holmes's words are voice 7, the narration is the narrator's.
    private val chapter = BookIndexer.assemble(0, listOf(RawBlock(BlockKind.PARAGRAPH, "“Come in, Watson,” said Holmes.")), BookLanguage.EN)
    private val book = Book(BookId("0123456789abcdef"), "B", null, BookLanguage.EN, listOf(Chapter(0, "c", "C", chapter.text.length, 0)), null, 1)
    private val quote = "“Come in, Watson,”".let { chapter.text.indexOf(it).let { s -> VoicedRange(s, s + it.length, 7, false) } }
    private val savedCast = PlaybackCast(VoiceCastMode.MULTI_VOICE, null, null, mapOf(SegmentRef(0, 0) to listOf(quote)))
    private var castLoads = mutableListOf<PlaybackCast?>()

    private val planner = CastPlanner(
        load = { _, _ -> savedCast.also { castLoads += it } },
        stamp = { CastStamp("MULTI_VOICE", null, 1, 1L) },
        generation = { 0L },
        defaults = { CastDefaults(VoiceCastMode.MULTI_VOICE, skipCues = false) },
        speech = SpeechPrep.STORED,
    )

    private suspend fun planOn(engine: EngineKind) =
        planner.plan(CastRequest(book, chapter, SegmentRef(0, 0), chapter.segments[0], engine, 1))

    /**
     * The switch only moves the engine. On: Eco reads the multi-voice book in one voice (no cast plan). Off: Quality
     * plans the same saved cast again, so the book's voices come back without anything having been rewritten.
     */
    @Test
    fun ecoIsSingleVoiceAndQualityRestoresTheCast() = runTest {
        var engine = EngineKind.QUALITY
        assertEquals(listOf(7, 1), planOn(engine)!!.map { it.voiceId })

        engine = EcoToggle.next(engine)
        assertEquals(EngineKind.ECO, engine)
        assertNull(planOn(engine))

        engine = EcoToggle.next(engine)
        assertEquals(EngineKind.QUALITY, engine)
        val restored = planOn(engine)
        assertNotNull(restored)
        assertEquals(listOf(7, 1), restored!!.map { it.voiceId })
        // The saved cast itself was never changed: still multi-voice, same ranges.
        assertEquals(VoiceCastMode.MULTI_VOICE, savedCast.mode)
        castLoads.forEach { assertEquals(savedCast, it) }
    }
}
