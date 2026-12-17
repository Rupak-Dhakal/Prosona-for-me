package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.model.SegmentRef
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlayedRingTest {
    private val ring = PlayedRing()
    private val key = PcmKey(EngineProfile(EngineKind.QUALITY, "q", 2), SynthesisParams(BookLanguage.EN))
    private fun ref(i: Int) = SegmentRef(0, i)

    @Test
    fun keepsTheHeardSegmentAndThreeBeforeIt() {
        (0..5).forEach { ring.put(ref(it), key, ShortArray(1)) }
        (0..5).forEach { ring.heard(ref(it)) }
        assertNull(ring.take(ref(1), key))
        (2..5).forEach { assertNotNull(ring.take(ref(it), key)) }
        assertEquals(4, ring.size())
    }

    @Test
    fun aDifferentKeyMisses() {
        ring.put(ref(0), key, ShortArray(1))
        assertNull(ring.take(ref(0), key.copy(params = key.params.copy(speed = 1.5f))))
    }

    @Test
    fun unheardSegmentsAreKeptUntilPlaybackPassesThem() {
        (0..3).forEach { ring.put(ref(it), key, ShortArray(1)) }
        ring.heard(ref(0))
        assertNotNull(ring.take(ref(3), key)) // buffered ahead: reusable after a flush
        ring.put(SegmentRef(1, 0), key, ShortArray(1))
        ring.heard(SegmentRef(1, 0)) // a skip far ahead
        assertNull(ring.take(ref(3), key))
    }

    @Test
    fun aDifferentCommaBreathMissesEvenAtTheSameTempoAndScale() {
        val breathing = key.copy(commaPauseMs = 160)
        ring.put(ref(0), breathing, ShortArray(1))
        assertNotNull(ring.take(ref(0), breathing))
        assertNull(ring.take(ref(0), breathing.copy(commaPauseMs = 320))) // pause scale 2.0
        assertNull(ring.take(ref(0), breathing.copy(commaPauseMs = 0))) // read in one piece
        // CALM at 1.0x and NATURAL at 0.9375x share the 0.90 tempo but not the breath (160 vs 128 ms).
        val multi = PcmKey(key.profile, key.params.copy(speed = 0.90f), listOf(SpeechSpan("a", 1, clauses = listOf("a,", "b."))), 1f, 160)
        ring.put(ref(1), multi, ShortArray(1))
        assertNull(ring.take(ref(1), multi.copy(commaPauseMs = 128)))
    }
}
