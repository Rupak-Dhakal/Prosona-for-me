package app.dinle.playback

import app.dinle.core.model.SegmentRef

/**
 * The audio end of the pipeline (§3.3). The real one is [AudioTrackSink]; PlaybackEngineTest uses a fake.
 * Every method is thread-safe; listener callbacks arrive on the sink's own thread.
 */
interface AudioSink {
    interface Listener {
        /** The first frame of [ref] is being heard now (audible time, not write time). */
        fun onAudible(epoch: Int, ref: SegmentRef, charStart: Int)

        /** Everything queued for [epoch] has been heard and nothing is left: an underrun or the end. */
        fun onDrained(epoch: Int)

        fun onError(epoch: Int, error: Throwable)
    }

    fun setListener(listener: Listener)

    /** Takes effect for the next chunk; recreates the output if the rate differs. */
    fun reconfigure(sampleRate: Int)

    /** Output gain 0..1 (the sleep timer's fade); kept across a recreated output. */
    fun setVolume(volume: Float)

    /** Queues a chunk; one whose epoch is not the one given to the last [pauseAndFlush] is dropped. */
    fun enqueue(chunk: PcmChunk)

    fun play()

    fun pause()

    /** Stops output, discards everything queued or unplayed, and from now on accepts only [epoch]. */
    fun pauseAndFlush(epoch: Int)

    /** Audio queued or written but not yet heard, gaps included. The producer's watermarks read this. */
    val bufferedMs: Long

    fun release()
}
