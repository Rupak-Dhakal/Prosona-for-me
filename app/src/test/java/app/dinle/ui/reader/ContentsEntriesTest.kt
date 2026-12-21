package app.dinle.ui.reader

import app.dinle.data.db.BookmarkEntity
import app.dinle.data.db.BookmarkKind
import app.dinle.ui.common.segmentedLabelsFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentsEntriesTest {
    private fun saved(id: Long, kind: String, chapter: Int, offset: Int): BookmarkEntity = BookmarkEntity(
        id = id,
        bookId = "book",
        bookTitleSnapshot = "Book",
        chapterIndex = chapter,
        sentenceIndex = 0,
        charOffset = offset,
        chapterTitleSnapshot = "Chapter $chapter",
        sentenceText = "Sentence $id.",
        kind = kind,
        note = null,
        createdAtEpochMs = 0L,
        updatedAtEpochMs = 0L,
    )

    @Test
    fun splitsByKindAndKeepsReadingOrder() {
        val input = listOf(
            saved(1, BookmarkKind.QUOTE, 0, 10),
            saved(2, BookmarkKind.BOOKMARK, 0, 50),
            saved(3, BookmarkKind.BOOKMARK, 1, 5),
            saved(4, BookmarkKind.QUOTE, 2, 0),
            saved(5, BookmarkKind.BOOKMARK, 2, 90),
        )
        val entries = contentsEntries(input)
        assertEquals(listOf(2L, 3L, 5L), entries.bookmarks.map { it.id })
        assertEquals(listOf(1L, 4L), entries.quotes.map { it.id })
    }

    @Test
    fun unknownKindsAreDropped() {
        val entries = contentsEntries(
            listOf(saved(1, "HIGHLIGHT", 0, 0), saved(2, "quote", 0, 1), saved(3, BookmarkKind.QUOTE, 0, 2)),
        )
        assertEquals(emptyList<BookmarkEntity>(), entries.bookmarks)
        assertEquals(listOf(3L), entries.quotes.map { it.id })
    }

    @Test
    fun nothingSavedGivesTwoEmptyTabs() {
        assertEquals(ContentsEntries(emptyList(), emptyList()), contentsEntries(emptyList()))
    }

    @Test
    fun labelsFitWhenTheWidestFitsItsEqualShare() {
        // 300 px over 3 buttons = 100 px each; 24 px padding leaves 76 px for a label.
        assertTrue(segmentedLabelsFit(listOf(40f, 76f, 60f), 300f, 24f))
        assertFalse(segmentedLabelsFit(listOf(40f, 76.5f, 60f), 300f, 24f))
    }

    @Test
    fun aShortLabelDoesNotLendSpaceToALongOne() {
        // The total (20 + 90 + 20 + 3 × 24 = 202) is under 300, but the buttons are equal: 90 + 24 > 100.
        assertFalse(segmentedLabelsFit(listOf(20f, 90f, 20f), 300f, 24f))
    }

    @Test
    fun degenerateInput() {
        assertTrue(segmentedLabelsFit(emptyList(), 0f, 24f))
        assertFalse(segmentedLabelsFit(listOf(0f), 0f, 0f))
        assertFalse(segmentedLabelsFit(listOf(10f), -5f, 0f))
    }
}
