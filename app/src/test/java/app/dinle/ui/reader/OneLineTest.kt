package app.dinle.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class OneLineTest {
    @Test fun aVersePreviewReadsItsBreaksAsSpacesAndKeepsItsLength() {
        val verse = "’Tis bitter cold,\nAnd I am sick at heart."
        assertEquals("’Tis bitter cold, And I am sick at heart.", oneLine(verse))
        assertEquals(verse.length, oneLine(verse).length)
        assertEquals("Who’s there?", oneLine("Who’s there?"))
    }
}
