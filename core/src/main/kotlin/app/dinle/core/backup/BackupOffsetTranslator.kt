package app.dinle.core.backup

import app.dinle.core.model.ChapterText
import app.dinle.core.text.OffsetRemapper

/**
 * A book already on this device, indexed by text pipeline [textVersion] into [chapterCount] chapters. [chapterText]
 * assembles one of its chapters; it is asked at most once per chapter, and null means the chapter cannot be read now.
 */
class TranslationTarget(
    val textVersion: Int,
    val chapterCount: Int,
    val chapterText: (Int) -> ChapterText?,
)

/**
 * v1.6.2: a backup written by an older text pipeline holds offsets into that pipeline's text. Merged as they are onto
 * a book this device has already re-indexed, they match nothing (a bookmark's merge key includes its offset): the
 * backup's bookmarks come back as duplicates at stale places, its newer notes miss the rows they belong to, and a newer
 * position lands on the wrong sentence.
 *
 * [translate] moves them onto the local text first, with the very [OffsetRemapper] calls the local re-index made: the
 * same sentence text, old offset and old chapter length on the same fresh text give the same location, so a mark both
 * sides hold lands exactly on the local row's offsets and the merge sees one bookmark. [BackupMerge] stays as it is.
 */
object BackupOffsetTranslator {
    /**
     * [data] with the position of every book [targets] names, and its bookmarks, moved onto that target's text, when
     * the backup's pipeline is older than the target's. Such a book then states the target's version, so a book that
     * ends up pending after all is not remapped a second time when its file comes back. Every other field, every other
     * book and a book whose text cannot be read are left as they were. Pure.
     */
    fun translate(data: BackupData, targets: Map<String, TranslationTarget>): BackupData {
        val books = data.books.toMutableList()
        val bookmarks = data.bookmarks.toMutableList()
        var changed = false
        for (hash in data.books.mapTo(LinkedHashSet()) { it.contentHash }) {
            val target = targets[hash] ?: continue
            val moves = movesFor(data, hash, target) ?: continue
            moves.books.forEach { (i, b) -> books[i] = b }
            moves.bookmarks.forEach { (i, m) -> bookmarks[i] = m }
            changed = true
        }
        return if (changed) data.copy(books = books, bookmarks = bookmarks) else data
    }

    /** New values by list index. */
    private class Moves(val books: Map<Int, BackupBook>, val bookmarks: Map<Int, BackupBookmark>)

    /**
     * Every move for book [hash], or null when there is nothing to move (the backup's pipeline is not older, or the
     * target has no chapters) or a chapter cannot be read: a book is moved whole or not at all, never half.
     */
    private fun movesFor(data: BackupData, hash: String, target: TranslationTarget): Moves? {
        if (target.chapterCount <= 0) return null
        val older = data.books.indices.filter { data.books[it].contentHash == hash && data.books[it].textVersion < target.textVersion }
        if (older.isEmpty()) return null
        val text = Texts(target, data.books[older.first()].chapters)
        val books = HashMap<Int, BackupBook>()
        for (i in older) books[i] = translateBook(data.books[i], target, text) ?: return null
        val bookmarks = HashMap<Int, BackupBookmark>()
        for ((i, mark) in data.bookmarks.withIndex()) {
            if (mark.bookContentHash == hash) bookmarks[i] = translateBookmark(mark, target, text) ?: return null
        }
        return Moves(books, bookmarks)
    }

    /** Null when the chapter it needs cannot be read: the whole book is then left untranslated, never half-moved. */
    private fun translateBook(book: BackupBook, target: TranslationTarget, text: Texts): BackupBook? {
        val old = book.chapterIndex ?: return book.copy(textVersion = target.textVersion)
        val chapter = OffsetRemapper.clampChapter(old, target.chapterCount) ?: return null
        val fresh = text.fresh(chapter) ?: return null
        val offset = OffsetRemapper.remapPosition(book.charOffset ?: 0, text.oldLength(old, fresh), fresh)
        return book.copy(chapterIndex = chapter, charOffset = offset, textVersion = target.textVersion)
    }

    /** Only the location moves: the quote, note, kind and both timestamps stay the backup's. */
    private fun translateBookmark(mark: BackupBookmark, target: TranslationTarget, text: Texts): BackupBookmark? {
        val chapter = OffsetRemapper.clampChapter(mark.chapterIndex, target.chapterCount) ?: return null
        val fresh = text.fresh(chapter) ?: return null
        val loc = OffsetRemapper.remapBookmark(mark.quoteText, mark.charOffset, text.oldLength(mark.chapterIndex, fresh), fresh)
        return mark.copy(chapterIndex = chapter, sentenceIndex = loc.sentenceIndex, charOffset = loc.charOffset)
    }

    /** One book's fresh chapters, each assembled once however many marks it holds, and its chapters' old lengths. */
    private class Texts(private val target: TranslationTarget, oldChapters: List<BackupChapter>) {
        private val fresh = HashMap<Int, ChapterText?>()
        private val oldLengths: Map<Int, Int> = oldChapters.associate { it.index to it.charCount }

        fun fresh(chapter: Int): ChapterText? = fresh.getOrPut(chapter) { target.chapterText(chapter) }

        /**
         * The length the old pipeline gave chapter [oldIndex], as the backup recorded it. A backup without that
         * chapter's length falls back to [fresh]'s own: the offset then stays where it is, clamped and snapped to a
         * sentence start, rather than collapsing to the chapter's start.
         */
        fun oldLength(oldIndex: Int, fresh: ChapterText): Int = oldLengths[oldIndex] ?: fresh.text.length
    }
}
