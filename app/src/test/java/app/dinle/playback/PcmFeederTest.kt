package app.dinle.playback

import app.dinle.core.model.SegmentRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmFeederTest {
    /**
     * Validates arguments exactly as AudioTrack.write(short[], int, int, int) does (ERROR_BAD_VALUE = -2), and
     * accepts at most [capacity] frames per call to mimic a non-blocking write into a nearly full track.
     */
    private class FakeTrack(var capacity: Int = Int.MAX_VALUE) : PcmFeeder.Output {
        val written = ArrayList<Short>()
        var calls = 0
        var maxRequest = 0

        override fun write(buf: ShortArray, offset: Int, size: Int): Int {
            calls++
            if (offset < 0 || size < 0 || offset + size < 0 || offset + size > buf.size) return BAD_VALUE
            assertTrue("zero-length write", size > 0)
            maxRequest = maxOf(maxRequest, size)
            val n = minOf(size, capacity)
            for (i in offset until offset + n) written.add(buf[i])
            return n
        }
    }

    private fun pcm(n: Int): ShortArray = ShortArray(n) { (it % 1000 + 1).toShort() }

    private fun chunk(pcm: ShortArray, gapMs: Int) = PcmChunk(1, SegmentRef(0, 0), 0, pcm, gapMs)

    private fun drain(feeder: PcmFeeder, track: FakeTrack) {
        var guard = 0
        while (!feeder.isIdle) {
            feeder.feed(track)
            check(++guard < 1_000_000) { "feeder never finished" }
        }
    }

    @Test
    fun longChapterBreakSilenceAt44100IsChunkedThroughTheZeroBuffer() {
        // A planned 1,400 ms chapter-break pause at 44.1 kHz = 61,740 silent frames.
        val c = chunk(pcm(30_000), gapMs = 1_400)
        val gap = GapPolicy.framesFor(c.gapMs, sampleRateHz = 44_100)
        assertEquals(61_740, gap)
        val feeder = PcmFeeder()
        val track = FakeTrack()
        feeder.start(c.pcm, gap)
        drain(feeder, track)

        assertEquals(30_000 + 61_740, track.written.size)
        assertEquals(c.pcm.toList(), track.written.subList(0, 30_000))
        assertTrue(track.written.subList(30_000, track.written.size).all { it == 0.toShort() })
        assertTrue("silence must be written in zero-buffer pieces", track.maxRequest <= 30_000)
    }

    @Test
    fun longChapterBreakSilenceAt48000WithPartialWrites() {
        val c = chunk(pcm(48_000), gapMs = 1_400)
        val gap = GapPolicy.framesFor(c.gapMs, sampleRateHz = 48_000)
        assertEquals(67_200, gap)
        val feeder = PcmFeeder()
        val track = FakeTrack(capacity = 1_237) // odd partial writes, never aligned with the zero buffer
        feeder.start(c.pcm, gap)
        drain(feeder, track)

        assertEquals(48_000 + 67_200, track.written.size)
        assertEquals(c.pcm.toList(), track.written.subList(0, 48_000))
        assertTrue(track.written.subList(48_000, track.written.size).all { it == 0.toShort() })
    }

    @Test
    fun feedStopsAtAPartialWriteAndReportsWhatWentIn() {
        val feeder = PcmFeeder()
        val track = FakeTrack(capacity = 100)
        feeder.start(pcm(250), silenceFrames = 50)
        assertEquals(300, feeder.pendingFrames)
        assertEquals(100, feeder.feed(track))
        assertEquals(1, track.calls) // a short write means the track is full: no busy retry
        assertEquals(200, feeder.pendingFrames)
        track.capacity = 0
        assertEquals(0, feeder.feed(track))
        assertEquals(200, feeder.pendingFrames)
        track.capacity = Int.MAX_VALUE
        assertEquals(200, feeder.feed(track))
        assertTrue(feeder.isIdle)
    }

    /** The device bug: a tail pad after a chunk longer than the pad was written from the old chunk's offset. */
    @Test
    fun tailPadAfterALongChunkStartsAtOffsetZero() {
        val feeder = PcmFeeder()
        val track = FakeTrack()
        feeder.start(pcm(200_000), silenceFrames = 19_845) // a chapter's last sentence + its 450 ms gap
        drain(feeder, track)
        feeder.padTail(14_112) // a typical 44.1 kHz track buffer, much shorter than the chunk
        drain(feeder, track)
        assertEquals(200_000 + 19_845 + 14_112, track.written.size)
    }

    @Test
    fun emptyPcmWithAGapWritesOnlySilence() {
        val feeder = PcmFeeder()
        val track = FakeTrack()
        feeder.start(ShortArray(0), silenceFrames = 7_938) // a lone symbol: nothing said, the gap kept
        drain(feeder, track)
        assertEquals(7_938, track.written.size)
        assertTrue(track.written.all { it == 0.toShort() })
    }

    @Test
    fun emptyChunkWithNoGapAndNonPositiveLengthsNeverReachTheTrack() {
        val feeder = PcmFeeder()
        val track = FakeTrack()
        feeder.start(ShortArray(0), silenceFrames = 0)
        assertTrue(feeder.isIdle)
        assertEquals(0, feeder.feed(track))
        feeder.start(ShortArray(0), silenceFrames = -5)
        feeder.padTail(0)
        feeder.padTail(-1)
        assertEquals(0, feeder.feed(track))
        assertEquals(0, track.calls)
    }

    @Test(expected = IllegalStateException::class)
    fun aNegativeTrackResultIsAnError() {
        val feeder = PcmFeeder()
        feeder.start(pcm(10), silenceFrames = 0)
        feeder.feed { _, _, _ -> BAD_VALUE }
    }

    @Test
    fun clearDropsPendingAudio() {
        val feeder = PcmFeeder()
        feeder.start(pcm(10), silenceFrames = 10)
        feeder.clear()
        assertTrue(feeder.isIdle)
        assertEquals(0, feeder.pendingFrames)
        assertFalse(feeder.feed(FakeTrack()) > 0)
    }

    private companion object {
        const val BAD_VALUE = -2
    }
}
