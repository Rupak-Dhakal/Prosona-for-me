package app.dinle.playback

import app.dinle.core.model.Block
import app.dinle.core.model.BlockKind
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.Chapter
import app.dinle.core.model.ChapterText
import app.dinle.core.model.ReadingPosition
import app.dinle.core.model.SegmentRef
import app.dinle.core.model.TextSegment
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.SynthesisParams
import app.dinle.core.tts.TtsEngine
import app.dinle.data.InstalledModel
import app.dinle.tts.EngineLoadException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

/** QUALITY speaks at 44.1 kHz, ECO at 22.05 kHz; every segment lasts [audioMs]. */
class FakeTtsEngine(override val profile: EngineProfile, private val audioMs: () -> Int) : TtsEngine {
    override val sampleRate: Int = if (profile.kind == EngineKind.QUALITY) 44_100 else 22_050
    override val languages: Set<BookLanguage> = setOf(BookLanguage.EN)
    override val voiceCount: Int = 1
    var closed = false

    override fun synthesize(text: String, params: SynthesisParams, isCancelled: () -> Boolean): ShortArray? =
        ShortArray(sampleRate * audioMs() / 1000)

    override fun close() {
        closed = true
    }
}

/**
 * Stands in for EngineManager. Synthesis calls from index [blockFrom] on wait for [gate], polling `isCancelled`
 * the way sherpa's progress callback does, and ignoring coroutine cancellation like a blocking native call.
 */
class FakeHost : EngineHost {
    val acquired = mutableListOf<EngineProfile>()
    val synthesized = mutableListOf<Pair<String, SynthesisParams>>()
    val failingKinds = mutableSetOf<EngineKind>()
    var audioMs = 100
    var blockFrom = Int.MAX_VALUE
    var gate = CompletableDeferred<Unit>()
    var acquireGate: CompletableDeferred<Unit>? = null
    var honorCancel = true
    var cancelledCalls = 0
    var releases = 0
    var lastProfile: EngineProfile? = null

    /** Virtual time a (re)load takes; like EngineManager, synthesize loads first if [profile] is not resident. */
    var loadMs = 0L

    /** Virtual time each synthesis takes, like a blocking native call (coroutine cancellation does not stop it). */
    var synthMs = 0L

    /** When each synthesis call started, read from [clock] (the test scheduler's virtual time). */
    val synthStartedAt = mutableListOf<Long>()
    var clock: () -> Long = { 0L }
    private var resident: EngineProfile? = null
    private var calls = 0

    override suspend fun release() {
        releases++
    }

    override suspend fun acquire(profile: EngineProfile): TtsEngine {
        acquireGate?.await()
        if (profile.kind in failingKinds) throw EngineLoadException(PlaybackError.MODEL_LOAD_FAILED, "fake failure")
        acquired += profile
        load(profile)
        return FakeTtsEngine(profile) { audioMs }
    }

    override suspend fun synthesize(
        profile: EngineProfile,
        text: String,
        params: SynthesisParams,
        isCancelled: () -> Boolean,
    ): ShortArray? {
        lastProfile = profile
        load(profile)
        synthStartedAt += clock()
        val call = calls++
        if (call >= blockFrom) {
            while (!gate.isCompleted) {
                if (honorCancel && isCancelled()) {
                    cancelledCalls++
                    return null
                }
                // Blocking native code does not see coroutine cancellation; only isCancelled stops it.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { delay(10) }
            }
        }
        if (synthMs > 0) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { delay(synthMs) }
            if (honorCancel && isCancelled()) return null
        }
        synthesized += text to params
        return FakeTtsEngine(profile) { audioMs }.synthesize(text, params, isCancelled)
    }

    private suspend fun load(profile: EngineProfile) {
        if (profile == resident) return
        if (loadMs > 0) delay(loadMs)
        resident = profile
    }
}

/** Records every chunk offered and lets the test decide when each one is "heard". */
class FakeSink : AudioSink {
    val offered = mutableListOf<PcmChunk>()
    val queue = ArrayDeque<PcmChunk>()
    var acceptedEpoch = 0
    var sampleRate = 0
    var playing = false
    var flushes = 0
    private var listener: AudioSink.Listener? = null

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun reconfigure(sampleRate: Int) {
        this.sampleRate = sampleRate
    }

    val volumes = mutableListOf<Float>()

    override fun setVolume(volume: Float) {
        volumes += volume
    }

    override fun enqueue(chunk: PcmChunk) {
        offered += chunk
        if (chunk.epoch == acceptedEpoch) queue.addLast(chunk)
    }

    override fun play() {
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun pauseAndFlush(epoch: Int) {
        acceptedEpoch = epoch
        playing = false
        flushes++
        queue.clear()
    }

    override val bufferedMs: Long
        get() = if (sampleRate == 0) 0 else queue.sumOf { it.pcm.size.toLong() } * 1000 / sampleRate

    override fun release() = Unit

    /** The next queued segment becomes audible. */
    fun hearNext(): PcmChunk {
        val chunk = queue.removeFirst()
        listener!!.onAudible(chunk.epoch, chunk.ref, chunk.charStart)
        return chunk
    }

    fun drain() {
        check(queue.isEmpty())
        listener!!.onDrained(acceptedEpoch)
    }

    fun fireStaleAudible(epoch: Int, ref: SegmentRef) = listener!!.onAudible(epoch, ref, 0)
}

class FakePositions : PositionWriter {
    val saved = mutableListOf<ReadingPosition>()
    var flushes = 0

    override fun save(position: ReadingPosition) {
        saved += position
    }

    override suspend fun flush() {
        flushes++
    }
}

/**
 * A book whose chapter i has segmentCounts[i] segments, two per paragraph block. Segment text is "c<ch>s<seg>."
 * so tests can see what was synthesized.
 */
object FakeBook {
    val id = BookId("0123456789abcdef")

    fun book(vararg segmentCounts: Int, language: BookLanguage = BookLanguage.EN): Pair<Book, (Int) -> ChapterText> {
        val texts = segmentCounts.mapIndexed { c, n -> chapterText(c, n) }
        var start = 0
        val chapters = texts.mapIndexed { c, t ->
            Chapter(c, "c$c.xhtml", "Chapter $c", t.text.length, start).also { start += t.text.length }
        }
        val book = Book(id, "Fake", "Author", language, chapters, null, 1)
        return book to { i -> texts[i] }
    }

    private fun chapterText(c: Int, n: Int): ChapterText {
        val sb = StringBuilder()
        val segments = mutableListOf<TextSegment>()
        val blocks = mutableListOf<Block>()
        var blockStart = 0
        for (s in 0 until n) {
            val b = s / 2
            if (s % 2 == 0 && s > 0) {
                blocks += Block(b - 1, BlockKind.PARAGRAPH, blockStart, sb.length)
                sb.append('\n')
                blockStart = sb.length
            } else if (s % 2 == 1) {
                sb.append(' ')
            }
            val text = "c${c}s$s."
            segments += TextSegment(s, b, sb.length, sb.length + text.length, text)
            sb.append(text)
        }
        if (n > 0) blocks += Block((n - 1) / 2, BlockKind.PARAGRAPH, blockStart, sb.length)
        return ChapterText(c, sb.toString(), blocks, segments)
    }

    val models = listOf(
        InstalledModel("q", EngineKind.QUALITY, "Q", "/q", setOf(BookLanguage.EN), 1, 44_100, 1, "MIT", 1),
        InstalledModel("e", EngineKind.ECO, "E", "/e", setOf(BookLanguage.EN), 1, 22_050, 1, "MIT", 1),
    )
}
