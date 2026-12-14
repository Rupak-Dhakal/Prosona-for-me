package app.dinle.core.text

import app.dinle.core.model.ChapterText

/** Where a saved sentence lands in re-indexed text: its segment index and that segment's start (display offset). */
data class RemappedLocation(val sentenceIndex: Int, val charOffset: Int)

/**
 * Moves persisted offsets (reading positions, bookmarks, quotes) from text indexed by an older `TEXT_PIPELINE_VERSION`
 * onto the freshly indexed chapter. Pure: the same inputs always give the same location.
 *
 * A position only knows its offset, so it maps proportionally (`old * freshLen / oldLen`) and snaps to the start of the
 * segment it lands in. A bookmark also knows its sentence's display text, so it first looks for that sentence in the
 * new segments and falls back to the proportional place only when the text is gone.
 */
object OffsetRemapper {
    /**
     * Shortest saved sentence that may match by containment (tier 3). Shorter text ("Yes.", "I") occurs too often for
     * "contains" to mean "is the same sentence"; the length applies to whichever side is the contained one.
     */
    const val MIN_CONTAINED_CHARS: Int = 16

    private val whitespaceRun = Regex("\\s+")

    /**
     * The chapter a location saved in [oldChapterIndex] belongs to among [freshChapterCount] chapters: clamped into
     * range, so a re-index that changes the chapter count never drops a location. Null when there are no chapters.
     */
    fun clampChapter(oldChapterIndex: Int, freshChapterCount: Int): Int? =
        if (freshChapterCount <= 0) null else oldChapterIndex.coerceIn(0, freshChapterCount - 1)

    /**
     * [oldCharOffset] (in a chapter that was [oldChapterLen] chars long) as an offset into [freshChapter]: mapped
     * proportionally, clamped into the text, then snapped to the start of the segment it lands in. A chapter that was
     * empty maps to its start; a chapter without segments gives 0.
     */
    fun remapPosition(oldCharOffset: Int, oldChapterLen: Int, freshChapter: ChapterText): Int {
        val mapped = proportional(oldCharOffset, oldChapterLen, freshChapter.text.length)
        return freshChapter.segments.getOrNull(freshChapter.segmentIndexAt(mapped))?.start ?: 0
    }

    /**
     * The new location of a bookmark on [sentenceText], saved at [oldCharOffset] of a chapter [oldChapterLen] chars
     * long. Searches [freshChapter]'s segments in three tiers, each keeping the match whose start is nearest the
     * proportional offset (the earlier one on a tie), so a sentence that occurs twice keeps its own occurrence:
     *  1. the segment's display text, trimmed, equals the saved text, trimmed;
     *  2. both equal once whitespace runs collapse to one space and case is folded (locale-invariant);
     *  3. one contains the other (normalized as in 2), the contained one being at least [MIN_CONTAINED_CHARS] long:
     *     a sentence the new segmenter merged with a neighbour, or split.
     * No match: the segment at the proportional offset. No segments at all: `(0, 0)`.
     */
    fun remapBookmark(sentenceText: String, oldCharOffset: Int, oldChapterLen: Int, freshChapter: ChapterText): RemappedLocation {
        val segments = freshChapter.segments
        if (segments.isEmpty()) return RemappedLocation(0, 0)
        val mapped = proportional(oldCharOffset, oldChapterLen, freshChapter.text.length)
        val wanted = sentenceText.trim()
        if (wanted.isNotEmpty()) {
            val displays = segments.map { freshChapter.text.substring(it.start, it.end).trim() }
            val exact = nearest(freshChapter, mapped) { displays[it] == wanted }
            if (exact != null) return exact
            val wantedNorm = normalize(wanted)
            val norms = displays.map(::normalize)
            val loose = nearest(freshChapter, mapped) { norms[it] == wantedNorm }
            if (loose != null) return loose
            // The normalized text is what is searched for: whitespace runs collapsed away can make it shorter.
            if (wantedNorm.length >= MIN_CONTAINED_CHARS) {
                val contained = nearest(freshChapter, mapped) { i ->
                    val seg = norms[i]
                    wantedNorm in seg || (seg.length >= MIN_CONTAINED_CHARS && seg in wantedNorm)
                }
                if (contained != null) return contained
            }
        }
        val idx = freshChapter.segmentIndexAt(mapped)
        return RemappedLocation(idx, segments[idx].start)
    }

    /** `old * freshLen / oldLen` in Long (no overflow), clamped to `[0, freshLen]`; an old length of 0 maps to 0. */
    private fun proportional(oldCharOffset: Int, oldChapterLen: Int, freshLen: Int): Int {
        if (oldChapterLen <= 0) return 0
        val mapped = oldCharOffset.toLong() * freshLen / oldChapterLen
        return mapped.coerceIn(0L, freshLen.toLong()).toInt()
    }

    /** Of the segments [matches] accepts, the one starting nearest [target]; null when none does. */
    private inline fun nearest(chapter: ChapterText, target: Int, matches: (Int) -> Boolean): RemappedLocation? {
        var best = -1
        var bestDistance = Long.MAX_VALUE
        for (i in chapter.segments.indices) {
            if (!matches(i)) continue
            val distance = kotlin.math.abs(chapter.segments[i].start.toLong() - target)
            if (distance < bestDistance) {
                best = i
                bestDistance = distance
            }
        }
        return if (best < 0) null else RemappedLocation(best, chapter.segments[best].start)
    }

    /** Whitespace collapsed (a `<br>` became '\n' in v1.5.3), case folded without a locale (Turkish-I safe). */
    private fun normalize(text: String): String = text.replace(whitespaceRun, " ").trim().lowercase()
}
