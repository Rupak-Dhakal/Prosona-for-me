package app.dinle.core.text

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OffsetRemapperTest {
    private fun chapter(vararg paragraphs: String): ChapterText =
        BookIndexer.assemble(0, paragraphs.map { RawBlock(BlockKind.PARAGRAPH, it) }, BookLanguage.EN)

    private fun ChapterText.display(index: Int): String = text.substring(segments[index].start, segments[index].end)

    private fun ChapterText.indexOf(sentence: String, from: Int = 0): Int =
        segments.indices.first { it >= from && display(it) == sentence }

    private val fresh = chapter(
        "The river rose all night long. Nobody in the village slept at all.",
        "At dawn the ferryman came back. He had seen the whole thing happen.",
        "The river rose all night long. The second flood was worse than the first.",
    )

    @Test
    fun `an exact sentence match wins over the proportional place`() {
        val target = fresh.indexOf("He had seen the whole thing happen.")
        // Proportionally the old offset points at the chapter start; the text still finds the sentence.
        val loc = OffsetRemapper.remapBookmark("He had seen the whole thing happen.", 0, 100, fresh)
        assertEquals(RemappedLocation(target, fresh.segments[target].start), loc)
    }

    @Test
    fun `a duplicated sentence resolves to the occurrence nearest the proportional offset`() {
        val first = fresh.indexOf("The river rose all night long.")
        val second = fresh.indexOf("The river rose all night long.", from = first + 1)
        val len = fresh.text.length
        val early = OffsetRemapper.remapBookmark("The river rose all night long.", 0, len, fresh)
        val late = OffsetRemapper.remapBookmark("The river rose all night long.", fresh.segments[second].start, len, fresh)
        assertEquals(first, early.sentenceIndex)
        assertEquals(second, late.sentenceIndex)
        assertEquals(fresh.segments[second].start, late.charOffset)
    }

    @Test
    fun `whitespace and case drift still match`() {
        val target = fresh.indexOf("At dawn the ferryman came back.")
        val loc = OffsetRemapper.remapBookmark("  at DAWN the\nferryman   came back. ", 0, 10, fresh)
        assertEquals(RemappedLocation(target, fresh.segments[target].start), loc)
    }

    @Test
    fun `a sentence merged into a longer segment matches by containment`() {
        val merged = chapter("Short opener here, then the remembered sentence continues; and it goes on further.")
        val loc = OffsetRemapper.remapBookmark("then the remembered sentence continues", 0, 50, merged)
        assertEquals(RemappedLocation(0, 0), loc)
        // ...and a split one: the new segment is contained in the old sentence.
        val split = chapter("Intro sentence that is long enough. The first half of the old sentence. Unrelated tail text here.")
        val half = split.indexOf("The first half of the old sentence.")
        val old = "The first half of the old sentence. And a second half the new segmenter cut off"
        assertEquals(half, OffsetRemapper.remapBookmark(old, 0, 200, split).sentenceIndex)
    }

    @Test
    fun `containment needs at least sixteen characters`() {
        val text = chapter("Yes, I agree with every one of you here. Then everyone left the room quietly together.")
        assertEquals(2, text.segments.size)
        // "Yes" is in the first sentence but too short to match by containment: the proportional place (the end) wins.
        val loc = OffsetRemapper.remapBookmark("Yes", text.text.length, text.text.length, text)
        assertEquals(1, loc.sentenceIndex)
    }

    @Test
    fun `the containment length is counted after whitespace collapses`() {
        val text = chapter("Yes, I agree with every one of you here. Then everyone left the room quietly together.")
        // 18 characters as saved, but only "yes, i agree" (12) once its spaces collapse: too short to match by containment.
        val loc = OffsetRemapper.remapBookmark("Yes,    I    agree", text.text.length, text.text.length, text)
        assertEquals(1, loc.sentenceIndex)
    }

    @Test
    fun `an unknown sentence falls back to the proportional segment`() {
        val len = fresh.text.length
        val loc = OffsetRemapper.remapBookmark("A sentence that no longer exists anywhere.", len / 2, len, fresh)
        val idx = fresh.segmentIndexAt(len / 2)
        assertEquals(RemappedLocation(idx, fresh.segments[idx].start), loc)
    }

    @Test
    fun `an empty fresh chapter gives the start`() {
        val empty = chapter()
        assertEquals(RemappedLocation(0, 0), OffsetRemapper.remapBookmark("Anything at all here.", 40, 80, empty))
        assertEquals(0, OffsetRemapper.remapPosition(40, 80, empty))
    }

    @Test
    fun `an old chapter of length zero maps to the first segment`() {
        assertEquals(0, OffsetRemapper.remapPosition(25, 0, fresh))
        assertEquals(RemappedLocation(0, 0), OffsetRemapper.remapBookmark("Not in the text, nowhere.", 25, 0, fresh))
    }

    @Test
    fun `positions map proportionally, clamp and snap to a segment start`() {
        val len = fresh.text.length
        val mid = OffsetRemapper.remapPosition(50, 100, fresh)
        assertEquals(fresh.segments[fresh.segmentIndexAt(len / 2)].start, mid)
        // An old offset past the old end clamps to the fresh end: the last segment.
        assertEquals(fresh.segments.last().start, OffsetRemapper.remapPosition(500, 100, fresh))
        assertEquals(0, OffsetRemapper.remapPosition(-5, 100, fresh))
        // Long arithmetic: a large offset times a large length does not overflow.
        assertEquals(fresh.segments.last().start, OffsetRemapper.remapPosition(Int.MAX_VALUE, Int.MAX_VALUE, fresh))
    }

    @Test
    fun `out-of-range chapters clamp into the fresh chapters`() {
        assertEquals(2, OffsetRemapper.clampChapter(7, 3))
        assertEquals(0, OffsetRemapper.clampChapter(-1, 3))
        assertEquals(1, OffsetRemapper.clampChapter(1, 3))
        assertNull(OffsetRemapper.clampChapter(0, 0))
    }
}
