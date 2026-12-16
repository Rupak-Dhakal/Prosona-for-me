package app.dinle.playback

/**
 * The write side of [AudioTrackSink] without the AudioTrack, so its frame arithmetic is unit-tested: queued chunks,
 * the frame each one starts at, and the [PcmFeeder] that writes a chunk's speech and then its trailing pause.
 *
 * Each chunk's silence follows its own PCM and precedes the next chunk's boundary, so the highlight stays on a
 * sentence until the first frame of the next one is heard. Frame counts are relative to the last [clear].
 * Not thread-safe; the sink calls it under its lock.
 */
class SinkTimeline(zeroFrames: Int = PcmFeeder.DEFAULT_ZERO_FRAMES) {
    private class Queued(val chunk: PcmChunk, val gapFrames: Int) {
        val frames: Int get() = chunk.pcm.size + gapFrames
    }

    private val queue = ArrayDeque<Queued>()
    private val boundaries = BoundaryTracker()
    private val feeder = PcmFeeder(zeroFrames)
    private var tailPadded = true

    /** Frames handed to the output so far, silence and tail pad included. */
    var writtenFrames: Long = 0
        private set

    /** End of the last chunk's trailing pause: once that is heard, everything real has been heard. */
    var audioEndFrame: Long = 0
        private set

    /** Speech plus pause of the chunks not yet started. */
    var queuedFrames: Long = 0
        private set

    /** Nothing queued and nothing left to write. */
    val isIdle: Boolean get() = queue.isEmpty() && feeder.isIdle

    fun enqueue(chunk: PcmChunk, sampleRate: Int) {
        val queued = Queued(chunk, GapPolicy.framesFor(chunk.gapMs, sampleRate))
        queue.addLast(queued)
        queuedFrames += queued.frames
    }

    /**
     * Writes what [out] takes without blocking: the current chunk, else the next one, else (once, after the last
     * chunk) [tailPadFrames] of silence, which MODE_STREAM may need before it plays a final partial buffer.
     */
    fun write(out: PcmFeeder.Output, tailPadFrames: Int): Int {
        if (feeder.isIdle) {
            if (queue.isNotEmpty()) {
                takeNext()
            } else if (!tailPadded && writtenFrames > 0) {
                tailPadded = true
                feeder.padTail(tailPadFrames)
            }
        }
        val n = feeder.feed(out)
        writtenFrames += n
        return n
    }

    /** Frames queued or written but not yet heard, pauses included. */
    fun bufferedFrames(playedFrames: Long): Long =
        queuedFrames + (writtenFrames + feeder.pendingFrames - playedFrames).coerceAtLeast(0)

    /** Removes and returns the segment starts heard by [playedFrames], in order. */
    fun reached(playedFrames: Long): List<BoundaryTracker.Boundary> = boundaries.reached(playedFrames)

    /** Everything written has been heard, the last trailing pause included. */
    fun isDrained(playedFrames: Long): Boolean = isIdle && playedFrames >= audioEndFrame

    fun clear() {
        queue.clear()
        boundaries.clear()
        feeder.clear()
        queuedFrames = 0
        writtenFrames = 0
        audioEndFrame = 0
        tailPadded = true
    }

    private fun takeNext() {
        val next = queue.removeFirst()
        queuedFrames -= next.frames
        val chunk = next.chunk
        boundaries.add(BoundaryTracker.Boundary(writtenFrames, chunk.epoch, chunk.ref, chunk.charStart))
        // PCM then the pause: the feeder writes the silence from its zero buffer, so nothing is copied here.
        feeder.start(chunk.pcm, next.gapFrames)
        audioEndFrame = writtenFrames + next.frames
        tailPadded = false
    }
}
