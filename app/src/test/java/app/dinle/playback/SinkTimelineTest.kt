package app.dinle.playback

import app.dinle.core.model.SegmentRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AudioTrackSink's write cursor (spec v3 §6 A3): each segment's speech, then its planned trailing pause as silence,
 * fed from the fixed zero buffer. Literal frame counts are worked out by hand (ms × rate / 1000, rounded).
 */
class SinkTimelineTest {
    /** Accepts everything and records each write, like a track with room to spare. */
    private class RecordingTrack : PcmFeeder.Output {
        val writes = mutableListOf<Pair<Boolean, Int>>() // (from the zero buffer, size)
        val samples = ArrayList<Short>()

        override fun write(buf: ShortArray, offset: Int, size: Int): Int {
            writes += buf.all { it == 0.toShort() } to size
            for (i in offset until offset + size) samples.add(buf[i])
            return size
        }
    }

    private fun speech(frames: Int): ShortArray = ShortArray(frames) { 1 }

    private fun chunk(segment: Int, pcm: ShortArray, gapMs: Int, epoch: Int = 1) =
        PcmChunk(epoch, SegmentRef(0, segment), segment * 100, pcm, gapMs)

    private fun SinkTimeline.writeAll(track: PcmFeeder.Output) {
        var guard = 0
        while (!isIdle) {
            write(track, tailPadFrames = 0)
            check(++guard < 10_000) { "timeline never drained its queue" }
        }
    }

    @Test
    fun gapFramesFollowTheChunksPauseAtEitherEngineRate() {
        assertEquals(36_162, GapPolicy.framesFor(820, 44_100)) // QUALITY
        assertEquals(18_081, GapPolicy.framesFor(820, 22_050)) // ECO
        assertEquals(46_305, GapPolicy.framesFor(1050, 44_100))
        assertEquals(23_153, GapPolicy.framesFor(1050, 22_050)) // 23,152.5 rounds up
        assertEquals(14_685, GapPolicy.framesFor(333, 44_100)) // 14,685.3
        assertEquals(7_343, GapPolicy.framesFor(333, 22_050)) // 7,342.65
        assertEquals(0, GapPolicy.framesFor(0, 44_100))
        assertEquals(0, GapPolicy.framesFor(-40, 44_100))
    }

    @Test
    fun theQueueCountsSpeechPlusExactlyThePlannedGap() {
        val timeline = SinkTimeline()
        timeline.enqueue(chunk(0, speech(1_000), gapMs = 820), sampleRate = 44_100)
        assertEquals(1_000L + 36_162, timeline.queuedFrames)
        timeline.enqueue(chunk(1, speech(500), gapMs = 820), sampleRate = 22_050)
        assertEquals(1_000L + 36_162 + 500 + 18_081, timeline.queuedFrames)
        // Nothing heard yet: everything queued is buffered, gaps included.
        assertEquals(timeline.queuedFrames, timeline.bufferedFrames(playedFrames = 0))
    }

    @Test
    fun aLongHeadingPauseIsFedInZeroBufferPiecesWithNoLargeWrite() {
        val timeline = SinkTimeline()
        val track = RecordingTrack()
        timeline.enqueue(chunk(0, speech(30_000), gapMs = 1050), sampleRate = 44_100)
        timeline.writeAll(track)

        assertEquals(30_000 + 46_305, track.samples.size)
        assertTrue(track.samples.subList(30_000, track.samples.size).all { it == 0.toShort() })
        val silence = track.writes.filter { it.first }.map { it.second }
        assertEquals(listOf(8_192, 8_192, 8_192, 8_192, 8_192, 5_345), silence)
        assertEquals(30_000L + 46_305, timeline.audioEndFrame)
        assertEquals(30_000L + 46_305, timeline.writtenFrames)
    }

    @Test
    fun theHighlightStaysOnSentenceOneThroughItsWholeTrailingPause() {
        val timeline = SinkTimeline()
        timeline.enqueue(chunk(0, speech(22_050), gapMs = 820), sampleRate = 44_100)
        timeline.enqueue(chunk(1, speech(10_000), gapMs = 400), sampleRate = 44_100)
        timeline.writeAll(RecordingTrack())

        assertEquals(listOf(0), timeline.reached(0).map { it.ref.segmentIndex })
        val sentenceTwoStarts = 22_050L + 36_162
        // Speech of sentence 1 is over, its silence is playing: still sentence 1.
        assertEquals(emptyList<Int>(), timeline.reached(22_050).map { it.ref.segmentIndex })
        assertEquals(emptyList<Int>(), timeline.reached(sentenceTwoStarts - 1).map { it.ref.segmentIndex })
        // Sentence 2's first audio frame moves it.
        val reached = timeline.reached(sentenceTwoStarts)
        assertEquals(listOf(1), reached.map { it.ref.segmentIndex })
        assertEquals(100, reached.single().charStart)
    }

    @Test
    fun aCommaBreathInsideTheBufferIsPlayedOnceAndKeepsTheHighlightOnItsSentence() {
        // v1.7.1: 100 ms + a 120 ms breath (5,292 zero frames) + 100 ms in one buffer, then the planned 400 ms pause.
        val clause = speech(4_410)
        val pcm = clause + ShortArray(5_292) + clause
        val timeline = SinkTimeline()
        timeline.enqueue(chunk(0, pcm, gapMs = 400), sampleRate = 44_100)
        timeline.enqueue(chunk(1, speech(1_000), gapMs = 400), sampleRate = 44_100)
        assertEquals(pcm.size + 17_640L + 1_000 + 17_640, timeline.queuedFrames) // the breath once, no extra gap
        timeline.writeAll(RecordingTrack())

        assertEquals(listOf(0), timeline.reached(0).map { it.ref.segmentIndex })
        // Inside the breath and after it the highlight stays on sentence 1; only sentence 2's first frame moves it.
        assertEquals(emptyList<Int>(), timeline.reached(4_410L + 2_000).map { it.ref.segmentIndex })
        assertEquals(emptyList<Int>(), timeline.reached(pcm.size + 17_640L - 1).map { it.ref.segmentIndex })
        assertEquals(listOf(1), timeline.reached(pcm.size + 17_640L).map { it.ref.segmentIndex })
    }

    @Test
    fun drainedOnlyOnceTheLastGapHasBeenHeard() {
        val timeline = SinkTimeline()
        timeline.enqueue(chunk(0, speech(1_000), gapMs = 100), sampleRate = 10_000) // 1,000 silent frames
        timeline.writeAll(RecordingTrack())
        assertTrue(timeline.isIdle)
        assertEquals(false, timeline.isDrained(playedFrames = 1_999))
        assertEquals(true, timeline.isDrained(playedFrames = 2_000))
        assertEquals(0L, timeline.bufferedFrames(playedFrames = 2_000))
        assertEquals(500L, timeline.bufferedFrames(playedFrames = 1_500))
    }

    @Test
    fun anEmptySentenceStillTakesItsPauseAndItsBoundary() {
        val timeline = SinkTimeline()
        val track = RecordingTrack()
        timeline.enqueue(chunk(0, ShortArray(0), gapMs = 400), sampleRate = 22_050) // a lone symbol
        timeline.enqueue(chunk(1, speech(100), gapMs = 0), sampleRate = 22_050)
        timeline.writeAll(track)
        assertEquals(8_820 + 100, track.samples.size)
        assertEquals(listOf(0), timeline.reached(0).map { it.ref.segmentIndex })
        assertEquals(listOf(1), timeline.reached(8_820).map { it.ref.segmentIndex })
    }

    @Test
    fun aTailPadIsAddedOnceAfterTheLastChunk() {
        val timeline = SinkTimeline()
        val track = RecordingTrack()
        timeline.enqueue(chunk(0, speech(100), gapMs = 0), sampleRate = 10_000)
        timeline.write(track, tailPadFrames = 50)
        assertEquals(100, track.samples.size)
        timeline.write(track, tailPadFrames = 50) // the queue is empty: pad once
        timeline.write(track, tailPadFrames = 50)
        assertEquals(150, track.samples.size)
        assertEquals(100L, timeline.audioEndFrame) // the pad is not audio: drained is judged before it
    }

    @Test
    fun clearDropsQueueBoundariesAndCounters() {
        val timeline = SinkTimeline()
        timeline.enqueue(chunk(0, speech(100), gapMs = 100), sampleRate = 10_000)
        timeline.write(RecordingTrack(), tailPadFrames = 0)
        timeline.clear()
        assertTrue(timeline.isIdle)
        assertEquals(0L, timeline.queuedFrames)
        assertEquals(0L, timeline.writtenFrames)
        assertEquals(0L, timeline.audioEndFrame)
        assertEquals(emptyList<Int>(), timeline.reached(Long.MAX_VALUE).map { it.ref.segmentIndex })
    }
}
