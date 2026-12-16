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
import app.dinle.core.tts.EngineKind
import app.dinle.data.cast.CastStamp
import app.dinle.data.cast.PlaybackCast
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A4's promise under Narration: "Uses a single voice in Power Saver; your cast returns automatically in Standard mode".
 * Moving the engine is all it takes (kept from v1.6.1's Eco switch test, which the two-axis UI retired).
 */
class PowerSaverCastRoundTripTest {
    // A book whose saved cast is Persona: Holmes's words are voice 7, the narration is the narrator's.
    private val chapter = BookIndexer.assemble(0, listOf(RawBlock(BlockKind.PARAGRAPH, "“Come in, Watson,” said Holmes.")), BookLanguage.EN)
    private val book = Book(BookId("0123456789abcdef"), "B", null, BookLanguage.EN, listOf(Chapter(0, "c", "C", chapter.text.length, 0)), null, 1)
    private val quote = "“Come in, Watson,”".let { chapter.text.indexOf(it).let { s -> VoicedRange(s, s + it.length, 7, false) } }
    private val savedCast = PlaybackCast(VoiceCastMode.MULTI_VOICE, null, null, mapOf(SegmentRef(0, 0) to listOf(quote)))
    private val castLoads = mutableListOf<PlaybackCast?>()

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
     * Power Saver reads the Persona book in one voice (no cast plan); Standard plans the same saved cast again, so the
     * book's voices come back without anything having been rewritten.
     */
    @Test
    fun powerSaverIsOneVoiceAndStandardRestoresTheCast() = runTest {
        assertEquals(listOf(7, 1), planOn(EngineKind.QUALITY)!!.map { it.voiceId })
        assertNull(planOn(EngineKind.ECO))
        val restored = planOn(EngineKind.QUALITY)
        assertNotNull(restored)
        assertEquals(listOf(7, 1), restored!!.map { it.voiceId })
        // The saved cast itself was never changed: still Persona, same ranges.
        assertEquals(VoiceCastMode.MULTI_VOICE, savedCast.mode)
        castLoads.forEach { assertEquals(savedCast, it) }
    }
}
