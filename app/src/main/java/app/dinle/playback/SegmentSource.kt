package app.dinle.playback

import app.dinle.core.model.Book
import app.dinle.core.model.ChapterText
import app.dinle.core.model.SegmentRef
import app.dinle.core.model.TextSegment
import app.dinle.core.prosody.SegmentContext

/** A segment plus its [context]: what :core's ProsodyPlanner needs to plan the tempo and the pause after it. */
data class SegmentItem(val ref: SegmentRef, val segment: TextSegment, val context: SegmentContext) {
    val endsBlock: Boolean get() = context.endsBlock
    val isHeading: Boolean get() = context.isHeading
}

/**
 * Book-level view over (chapter, segment) (§3.3). Chapter text comes from [load] (the app passes the LRU-3
 * ChapterTextCache), and chapters without segments are skipped in every direction.
 */
class SegmentSource(val book: Book, private val load: suspend (chapterIndex: Int) -> ChapterText) {
    // The producer walks one chapter at a time; keeping it here saves a cache lookup per segment.
    private var last: ChapterText? = null

    suspend fun chapter(index: Int): ChapterText =
        last?.takeIf { it.chapterIndex == index } ?: load(index).also { last = it }

    /** [ref] if it exists; otherwise the nearest existing segment at or after it; null if nothing follows. */
    suspend fun normalize(ref: SegmentRef): SegmentRef? {
        val chapterIndex = ref.chapterIndex.coerceIn(0, book.chapters.lastIndex.coerceAtLeast(0))
        if (book.chapters.isEmpty()) return null
        val text = chapter(chapterIndex)
        if (text.segments.isNotEmpty()) {
            return SegmentRef(chapterIndex, ref.segmentIndex.coerceIn(0, text.segments.lastIndex))
        }
        return firstFrom(chapterIndex + 1)
    }

    suspend fun item(ref: SegmentRef): SegmentItem? {
        val text = chapter(ref.chapterIndex)
        val segment = text.segments.getOrNull(ref.segmentIndex) ?: return null
        return SegmentItem(ref, segment, SegmentContext.of(text, ref.segmentIndex))
    }

    suspend fun next(ref: SegmentRef): SegmentRef? {
        val text = chapter(ref.chapterIndex)
        if (ref.segmentIndex + 1 <= text.segments.lastIndex) return SegmentRef(ref.chapterIndex, ref.segmentIndex + 1)
        return firstFrom(ref.chapterIndex + 1)
    }

    suspend fun previous(ref: SegmentRef): SegmentRef? {
        if (ref.segmentIndex > 0) return SegmentRef(ref.chapterIndex, ref.segmentIndex - 1)
        for (c in ref.chapterIndex - 1 downTo 0) {
            val count = chapter(c).segments.size
            if (count > 0) return SegmentRef(c, count - 1)
        }
        return null
    }

    /** [ref] moved by [delta] segments across chapters, stopping at the first or last segment of the book. */
    suspend fun offset(ref: SegmentRef, delta: Int): SegmentRef {
        var r = ref
        repeat(kotlin.math.abs(delta)) {
            r = (if (delta > 0) next(r) else previous(r)) ?: return r
        }
        return r
    }

    private suspend fun firstFrom(chapterIndex: Int): SegmentRef? {
        for (c in chapterIndex..book.chapters.lastIndex) {
            if (chapter(c).segments.isNotEmpty()) return SegmentRef(c, 0)
        }
        return null
    }
}
