package app.dinle.playback

import app.dinle.core.model.SegmentRef
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams

/**
 * What a PCM buffer was made with; a lookup only hits when the next segment would be synthesized identically.
 * v1.5.0: [voicing] is the multi-voice plan (texts and speakers) or null for the single-voice path, whose key is
 * therefore exactly the v1.4 one.
 */
data class PcmKey(
    val profile: EngineProfile,
    val params: SynthesisParams,
    val voicing: List<SpeechSpan>? = null,
    /** The pause scale a multi-voice buffer was joined with (1 for a single-voice one, whose gaps come from the sink). */
    val pauseScale: Float = 1f,
    /**
     * v1.7.1: the comma breath baked into the buffer (ProsodyPlan.commaPauseMs), 0 when it was made in one piece. A
     * Rhythm or pause-scale change that moves the breath misses the ring, so stale breaths are never replayed; a
     * sentence with no breath keeps its entry, as its audio does not depend on it.
     */
    val commaPauseMs: Int = 0,
)

/**
 * Phase 5: keeps the PCM of the segment being heard plus the [PLAYED] before it, so ◀ sentence and the
 * replay-on-resume (pause > 10 s) restart from memory instead of the model. It also remembers what was
 * synthesized but not yet heard ("ahead"): a restart flushes the sink, and those buffers are then reused rather
 * than synthesized again. "Ahead" never outgrows one flushed buffer: entries behind the heard segment are dropped.
 *
 * Touched by the producer and the actor, which share one dispatcher; synchronized anyway, as it is cheap.
 */
class PlayedRing {
    private class Entry(val key: PcmKey, val pcm: ShortArray)

    private val played = LinkedHashMap<SegmentRef, Entry>() // oldest first
    private val ahead = HashMap<SegmentRef, Entry>()

    /** The producer made (or reused) [pcm] for [ref]. */
    @Synchronized
    fun put(ref: SegmentRef, key: PcmKey, pcm: ShortArray) {
        if (played.containsKey(ref)) played[ref] = Entry(key, pcm) else ahead[ref] = Entry(key, pcm)
    }

    /** The PCM for [ref] if it was made with [key]. */
    @Synchronized
    fun take(ref: SegmentRef, key: PcmKey): ShortArray? =
        (played[ref] ?: ahead[ref])?.takeIf { it.key == key }?.pcm

    /** [ref] became audible: it joins the played ring, and nothing behind it stays "ahead". */
    @Synchronized
    fun heard(ref: SegmentRef) {
        val entry = ahead.remove(ref) ?: played.remove(ref)
        if (entry != null) played[ref] = entry
        while (played.size > PLAYED + 1) played.remove(played.keys.first())
        ahead.keys.removeAll { it.isAtOrBefore(ref) && it != ref }
    }

    @Synchronized
    fun clear() {
        played.clear()
        ahead.clear()
    }

    @Synchronized
    fun size(): Int = played.size + ahead.size

    companion object {
        /** Segments kept behind the one being heard (PLAN Phase 5: "the last 3 played segments"). */
        const val PLAYED: Int = 3
    }
}

/** Book order: this segment is [other] or comes before it. */
internal fun SegmentRef.isAtOrBefore(other: SegmentRef): Boolean =
    chapterIndex < other.chapterIndex || (chapterIndex == other.chapterIndex && segmentIndex <= other.segmentIndex)
