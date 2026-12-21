package app.dinle.ui.reader

import app.dinle.data.db.BookmarkEntity
import app.dinle.data.db.BookmarkKind

/** §13.5: the Contents sheet's Bookmarks and Quotes tabs, each in reading order. */
data class ContentsEntries(val bookmarks: List<BookmarkEntity>, val quotes: List<BookmarkEntity>)

/**
 * Splits a book's saved sentences by [BookmarkEntity.kind], the v1.2 rule the Journal uses too, so no query changes
 * and Room stays at v4. The input already comes in reading order (`observeForBook`: chapterIndex, charOffset) and a
 * stable filter keeps it. A kind this version does not know (a newer backup) is dropped rather than shown in the
 * wrong tab.
 */
fun contentsEntries(saved: List<BookmarkEntity>): ContentsEntries = ContentsEntries(
    bookmarks = saved.filter { it.kind == BookmarkKind.BOOKMARK },
    quotes = saved.filter { it.kind == BookmarkKind.QUOTE },
)
