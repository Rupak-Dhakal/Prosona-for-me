package app.dinle.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * §3.3 sink: one "tts-audio" thread at THREAD_PRIORITY_AUDIO writes PCM16 mono into a MODE_STREAM AudioTrack,
 * appends each chunk's planned trailing pause ([PcmChunk.gapMs]) after its speech, and every 40 ms turns
 * `getTimestamp` into audible-segment events. The frame bookkeeping lives in the pure [SinkTimeline].
 *
 * Writes are non-blocking so the same thread can poll the clock while the track's buffer is full.
 * All mutable state is guarded by [lock]; listener calls happen outside it.
 */
class AudioTrackSink : AudioSink {
    private val lock = ReentrantLock()
    private val wake = lock.newCondition()
    private val timeline = SinkTimeline()
    private val timestamp = AudioTimestamp()

    private var listener: AudioSink.Listener? = null
    private var acceptedEpoch = 0
    private var sampleRate = 0
    private var volume = 1f
    private var track: AudioTrack? = null
    private var trackBufferFrames = 0
    private var wantPlaying = false
    private var released = false

    // Frame counts below are relative to the last flush (§3.3 "rebase the frame counter").
    private var baseFrame = 0L
    private var flushNanos = 0L
    private var playedFrames = 0L
    private val output = PcmFeeder.Output { buf, offset, size ->
        track!!.write(buf, offset, size, AudioTrack.WRITE_NON_BLOCKING)
    }
    private var drainedReported = true
    private var lastPollNanos = 0L

    private val thread = Thread(::loop, THREAD_NAME).apply { isDaemon = true; start() }

    override fun setListener(listener: AudioSink.Listener) = lock.withLock { this.listener = listener }

    override fun reconfigure(sampleRate: Int) = lock.withLock {
        if (sampleRate == this.sampleRate) return@withLock
        releaseTrack()
        this.sampleRate = sampleRate
        resetTimeline()
    }

    override fun setVolume(volume: Float) = lock.withLock {
        this.volume = volume.coerceIn(0f, 1f)
        track?.setVolume(this.volume)
        Unit
    }

    override fun enqueue(chunk: PcmChunk) = lock.withLock {
        if (chunk.epoch != acceptedEpoch || sampleRate == 0) return@withLock // stale run: dropped (§3.3 epoch fencing)
        timeline.enqueue(chunk, sampleRate)
        drainedReported = false
        wake.signal()
    }

    override fun play() {
        lock.withLock {
            wantPlaying = true
            track?.play()
            wake.signal()
        }
    }

    override fun pause() {
        lock.withLock {
            wantPlaying = false
            track?.pause()
        }
    }

    override fun pauseAndFlush(epoch: Int) {
        lock.withLock {
            acceptedEpoch = epoch
            wantPlaying = false
            track?.let {
                it.pause()
                it.flush()
            }
            resetTimeline()
        }
    }

    override val bufferedMs: Long
        get() = lock.withLock {
            if (sampleRate == 0) return 0
            timeline.bufferedFrames(playedFrames) * 1000 / sampleRate
        }

    override fun release() {
        lock.withLock {
            released = true
            releaseTrack()
            wake.signal()
        }
        thread.join(500)
    }

    private fun resetTimeline() {
        timeline.clear()
        playedFrames = 0
        drainedReported = true
        baseFrame = track?.headFrames() ?: 0
        flushNanos = System.nanoTime()
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        while (true) {
            var audible: List<BoundaryTracker.Boundary> = emptyList()
            var drainedEpoch: Int? = null
            var error: Throwable? = null
            val target: AudioSink.Listener?
            val epoch: Int
            lock.withLock {
                if (released) return
                target = listener
                epoch = acceptedEpoch
                if (!wantPlaying || sampleRate == 0 || (drainedReported && timeline.isIdle)) {
                    wake.await() // paused or idle: no polling, no wakeups
                    return@withLock
                }
                try {
                    val wrote = writeSome()
                    val now = System.nanoTime()
                    if (now - lastPollNanos >= POLL_NANOS) {
                        lastPollNanos = now
                        playedFrames = estimatePlayed(now)
                        audible = timeline.reached(playedFrames)
                        if (!drainedReported && timeline.isDrained(playedFrames)) {
                            drainedReported = true
                            drainedEpoch = epoch
                        }
                    }
                    if (!wrote) wake.await(IDLE_WAIT_MS, TimeUnit.MILLISECONDS)
                } catch (e: Exception) {
                    error = e
                    wantPlaying = false
                }
            }
            audible.forEach { target?.onAudible(it.epoch, it.ref, it.charStart) }
            drainedEpoch?.let { target?.onDrained(it) }
            error?.let { target?.onError(epoch, it) }
        }
    }

    /** Writes what fits without blocking. Returns true if any frames went into the track. */
    private fun writeSome(): Boolean {
        if (track == null) {
            track = createTrack().also {
                it.setVolume(volume)
                baseFrame = it.headFrames()
                it.play()
            }
        }
        // A track-buffer tail pad lets MODE_STREAM play a final partial buffer; this is the path a chapter break
        // takes while the next chapter is segmented (the old -2 crash).
        return timeline.write(output, tailPadFrames = trackBufferFrames) > 0
    }

    private fun estimatePlayed(now: Long): Long {
        val t = track ?: return 0
        val hasTimestamp = t.getTimestamp(timestamp)
        return BoundaryTracker.playedFrames(
            headFrames = t.headFrames(),
            baseFrame = baseFrame,
            timestampFrame = if (hasTimestamp) timestamp.framePosition else null,
            timestampNanos = if (hasTimestamp) timestamp.nanoTime else null,
            flushNanos = flushNanos,
            nowNanos = now,
            sampleRate = sampleRate,
            playing = t.playState == AudioTrack.PLAYSTATE_PLAYING,
        )
    }

    private fun createTrack(): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        require(minBytes > 0) { "unsupported sample rate $sampleRate" }
        val bufferBytes = minBytes * BUFFER_MULTIPLIER
        trackBufferFrames = bufferBytes / BYTES_PER_FRAME
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferBytes)
            .build()
            .also {
                // A track the system could not set up answers every write with an error: fail clearly instead.
                if (it.state != AudioTrack.STATE_INITIALIZED) {
                    it.release()
                    error("AudioTrack not initialized at $sampleRate Hz")
                }
            }
    }

    private fun releaseTrack() {
        track?.let {
            it.pause()
            it.flush()
            it.release()
        }
        track = null
    }

    /** playbackHeadPosition is an unsigned 32-bit counter. */
    private fun AudioTrack.headFrames(): Long = playbackHeadPosition.toLong() and 0xFFFF_FFFFL

    companion object {
        const val THREAD_NAME: String = "tts-audio"
        private const val BUFFER_MULTIPLIER = 4
        private const val BYTES_PER_FRAME = 2
        private const val POLL_NANOS = 40_000_000L
        private const val IDLE_WAIT_MS = 10L
    }
}
