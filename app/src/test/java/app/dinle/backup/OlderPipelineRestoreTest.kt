package app.dinle.backup

import android.content.ContentResolver
import app.dinle.core.backup.BackupData
import app.dinle.core.backup.BackupFormat
import app.dinle.core.backup.BackupMerge
import app.dinle.core.backup.BookmarkNoteUpdate
import app.dinle.core.backup.MergePlan
import app.dinle.core.backup.Sha256
import app.dinle.core.epub.BookIndexer
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ChapterText
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.data.BookRepository
import app.dinle.data.ChapterTextCache
import app.dinle.data.PositionRepository
import app.dinle.data.db.BookmarkEntity
import app.dinle.data.db.BookmarkKind
import app.dinle.data.db.PositionEntity
import app.dinle.data.repository.BookmarkRepository
import app.dinle.data.repository.FakeBookmarkDao
import app.dinle.importer.EpubImporter
import app.dinle.importer.ImportResult
import app.dinle.importer.InMemoryBookDao
import app.dinle.importer.NoPositionsDao
import app.dinle.importer.PdfImportFixtures
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * QA regression (v1.6.2): a backup taken while a book was indexed by pipeline 1 is restored onto this device after the
 * book was re-indexed by pipeline 2 here, so its local position and bookmarks already sit at pipeline 2 offsets. The
 * restore translates the backup's offsets first ([EpubImporter.mergeWithLocalOffsets]): the backup's bookmarks match the
 * local rows instead of duplicating them at stale offsets, newer notes update those rows in place, a newer position and a
 * new bookmark land on pipeline 2 text, and restoring the same file again changes nothing.
 */
class OlderPipelineRestoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** What pipeline 2 extracts from the fixture EPUB: one paragraph of three sentences. */
    private val sentences = listOf(
        "Alpha comes first in this little story.",
        "Beta is the second sentence right here.",
        "Gamma closes the whole chapter for good.",
    )
    private val epub = PdfImportFixtures.epubBytes(sentences.joinToString(" "))
    private val hash = Sha256.hex(epub)
    private val id = BookId(BackupFormat.bookIdFor(hash))

    /** The same chapter as pipeline 1 is pretended to have read it: an extra marker sentence in front. */
    private val oldText = "Old marker text that v1 kept in. " + sentences.joinToString(" ")

    private val dao = InMemoryBookDao()
    private val books = BookRepository(dao)
    private val positionDao = NoPositionsDao()
    private val bookmarkDao = FakeBookmarkDao()
    private lateinit var importer: EpubImporter

    /** The phone's Room rows, as the restore's merge reads them. */
    private fun rows(): RoomRows = RoomRows(
        books = dao.books.values.toList(),
        chapters = dao.chapters.values.flatten(),
        positions = listOfNotNull(positionDao.saved.lastOrNull()),
        bookmarks = bookmarkDao.rows.value,
    )

    private fun mark(kind: String, sentence: String, note: String?) = BookmarkEntity(
        bookId = id.value,
        bookTitleSnapshot = "Epub Book",
        chapterIndex = 0,
        sentenceIndex = sentences.indexOf(sentence) + 1,
        charOffset = oldText.indexOf(sentence),
        chapterTitleSnapshot = "c1",
        sentenceText = sentence,
        kind = kind,
        note = note,
        createdAtEpochMs = 555L,
        updatedAtEpochMs = 777L,
    )

    /**
     * Pipeline 1's state (the place on "Gamma", a bookmark on "Beta", a noted quote on "Gamma") is exported, then this
     * device re-indexes the book by pipeline 2. Returns the backup.
     */
    private suspend fun TestScope.backupThenReindex(): BackupData {
        importer = EpubImporter(
            contentResolver = object : ContentResolver(null) {},
            booksDir = tmp.newFolder("books"),
            coversDir = tmp.newFolder("covers"),
            books = books,
            positions = PositionRepository(positionDao, backgroundScope),
            cache = ChapterTextCache(books),
            bookmarks = BookmarkRepository(bookmarkDao),
        )
        assertEquals(ImportResult.Imported(id), importer.importFrom { epub.inputStream() })
        dao.books[id.value] = dao.books.getValue(id.value).copy(textVersion = 1)
        dao.chapters[id.value] = dao.chapters.getValue(id.value).map { it.copy(charCount = oldText.length) }
        positionDao.upsert(PositionEntity(id.value, 0, oldText.indexOf(sentences[2]), "TTS", 123L))
        bookmarkDao.insert(mark(BookmarkKind.BOOKMARK, sentences[1], note = null))
        bookmarkDao.insert(mark(BookmarkKind.QUOTE, sentences[2], note = "mine"))
        val backup = BackupSnapshot.toBackupData(rows(), null).data
        assertEquals(1, backup.books.single().textVersion)

        importer.reindexIfStale(books.book(id)!!)
        assertEquals(TEXT_PIPELINE_VERSION, dao.books.getValue(id.value).textVersion)
        return backup
    }

    private suspend fun freshText(): ChapterText =
        BookIndexer.chapterText(File(dao.books.getValue(id.value).filePath), books.book(id)!!.chapters[0], BookLanguage.EN)

    private fun ChapterText.startOf(sentence: String): Pair<Int, Int> {
        val i = segments.indices.first { text.substring(segments[it].start, segments[it].end) == sentence }
        return i to segments[i].start
    }

    /** The restore's merge, as RestoreTransaction runs it, behind the importer's translation. */
    private suspend fun restore(writer: FakeRestoreWriter, backup: BackupData): MergePlan =
        importer.mergeWithLocalOffsets(backup) { data ->
            BackupMerge.plan(BackupSnapshot.toLocalSnapshot(writer.rows()), data).also { PlanApplier.apply(it, writer) }
        }

    /** The backup as the other device left it later: [note] on its "Gamma" quote, edited after this device's copy. */
    private fun BackupData.withQuoteNote(note: String, at: Long): BackupData =
        copy(bookmarks = bookmarks.map { if (it.isQuote) it.copy(noteText = note, updatedAtEpochMs = at) else it })

    /** The other device read on to "Beta" after this device's last save. */
    private fun BackupData.withNewerPlaceOnBeta(): BackupData =
        copy(books = books.map { it.copy(charOffset = oldText.indexOf(sentences[1]), updatedAtEpochMs = 5_000L) })

    /** The other device bookmarked "Alpha", at pipeline 1's offset; this device has no such bookmark. */
    private fun BackupData.withNewBookmarkOnAlpha(): BackupData {
        val beta = bookmarks.single { !it.isQuote }
        val alpha = beta.copy(
            quoteText = sentences[0], sentenceIndex = 1, charOffset = oldText.indexOf(sentences[0]),
            createdAtEpochMs = 4_000L, updatedAtEpochMs = 4_000L,
        )
        return copy(bookmarks = bookmarks + alpha)
    }

    @Test
    fun `a pipeline 1 backup restored onto the remapped book duplicates nothing and updates the note in place`() = runTest {
        val backup = backupThenReindex().withQuoteNote("edited elsewhere", at = 999L)
        val local = rows()
        val gamma = local.bookmarks.single { it.kind == BookmarkKind.QUOTE }
        // The defect: merged as they are, the stale offsets match no local row.
        assertEquals(2, BackupMerge.plan(BackupSnapshot.toLocalSnapshot(local), backup).bookmarksToInsert.size)

        val writer = FakeRestoreWriter(local)
        val plan = restore(writer, backup)

        assertTrue(plan.bookmarksToInsert.isEmpty())
        assertEquals(listOf(BookmarkNoteUpdate(gamma.id, "edited elsewhere", 999L)), plan.bookmarkUpdates)
        assertTrue(plan.bookUpdates.isEmpty())
        assertEquals(2, writer.bookmarks.size)
        // The note changed on the row that already sits on pipeline 2's "Gamma"; nothing else of it did.
        assertEquals(gamma.copy(note = "edited elsewhere", updatedAtEpochMs = 999L), writer.bookmarks.single { it.id == gamma.id })
        assertEquals(local.positions, writer.positions.values.toList())
    }

    @Test
    fun `a newer position and a new bookmark from a pipeline 1 backup land on pipeline 2 offsets`() = runTest {
        val backup = backupThenReindex().withNewerPlaceOnBeta().withNewBookmarkOnAlpha()
        val alpha = backup.bookmarks.last()
        val fresh = freshText()

        val writer = FakeRestoreWriter(rows())
        val plan = restore(writer, backup)

        val update = plan.bookUpdates.single()
        assertTrue(update.takeIncomingState)
        // Proportionally into the new text, snapped to the start of the sentence it lands in: "Beta".
        assertEquals(0 to fresh.startOf(sentences[1]).second, update.incoming.chapterIndex to update.incoming.charOffset)
        assertEquals(PositionEntity(id.value, 0, fresh.startOf(sentences[1]).second, "TTS", 5_000L), writer.positions.getValue(id.value))

        val inserted = plan.bookmarksToInsert.single()
        assertEquals(fresh.startOf(sentences[0]), inserted.sentenceIndex to inserted.charOffset)
        assertEquals(alpha.copy(sentenceIndex = inserted.sentenceIndex, charOffset = inserted.charOffset), inserted)
        assertTrue(plan.bookmarkUpdates.isEmpty())
        assertEquals(3, writer.bookmarks.size)
    }

    @Test
    fun `restoring the same pipeline 1 backup twice changes nothing the second time`() = runTest {
        val backup = backupThenReindex().withQuoteNote("edited elsewhere", at = 999L).withNewerPlaceOnBeta().withNewBookmarkOnAlpha()
        val writer = FakeRestoreWriter(rows())
        val first = restore(writer, backup)
        assertEquals(1, first.bookmarksToInsert.size)
        assertEquals(1, first.bookmarkUpdates.size)
        assertEquals(1, first.bookUpdates.size)
        val after = writer.rows()

        val second = restore(writer, backup)

        assertTrue(second.pendingBooks.isEmpty())
        assertTrue(second.bookUpdates.isEmpty())
        assertTrue(second.bookmarksToInsert.isEmpty())
        assertTrue(second.bookmarkUpdates.isEmpty())
        assertEquals(after, writer.rows())
    }
}
