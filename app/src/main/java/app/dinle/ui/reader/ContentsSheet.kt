package app.dinle.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dinle.R
import app.dinle.core.epub.TocNavigation
import app.dinle.core.epub.TocNode
import app.dinle.core.model.Book
import app.dinle.data.db.BookmarkEntity
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.theme.TABULAR_NUMS
import kotlin.math.max

private const val TAB_CHAPTERS = 0
private const val TAB_BOOKMARKS = 1
private const val TAB_QUOTES = 2

/**
 * §13.5 narrow-screen budget for the tab labels, shared with `ContentsTabsFitTest`. Material's default segmented
 * button padding is 24 dp a side, which leaves a 360 dp phone about 54 dp per Turkish label; 8 dp a side leaves 86.
 */
internal const val CONTENTS_TAB_PADDING_DP: Float = 8f

/** The smallest size a tab label auto-shrinks to before it would have to clip. */
internal const val CONTENTS_TAB_LABEL_MIN_SP: Float = 10f

/**
 * Spec §10.6: every chapter, the current one marked, the one being read aloud with a wave. v1.2 added the book's
 * bookmarks; v1.4 rc2 §13.5 splits them into a Bookmarks and a Quotes tab by kind ([contentsEntries]).
 */
@Composable
fun ContentsSheet(
    book: Book,
    current: Int,
    listen: ListenState,
    bookmarks: List<BookmarkEntity>,
    /** v1.4 rc3 §14.1: the contents tree (`vm.contents`); null while loading, then the flat fallback is shown. */
    contents: List<TocNode>?,
    /** The reading place in chapter [current] (`vm.anchorOffset`): picks the active entry and its open branch. */
    currentOffset: Int,
    /** The audible sentence's (chapterIndex, charOffset) while listening, for the wave mark; null otherwise. */
    audible: Pair<Int, Int>?,
    /** Opens a contents entry at its (chapterIndex, charOffset). */
    onOpenEntry: (chapterIndex: Int, charOffset: Int) -> Unit,
    onOpenBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (BookmarkEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    DinleSheet(title = stringResource(R.string.reader_contents), onDismiss = onDismiss, scrollable = false) {
        var tab by rememberSaveable { mutableIntStateOf(TAB_CHAPTERS) }
        val tabs = listOf(R.string.contents_tab_chapters, R.string.contents_tab_bookmarks, R.string.contents_tab_quotes)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
            tabs.forEachIndexed { i, label ->
                SegmentedButton(
                    selected = tab == i,
                    onClick = { tab = i },
                    shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                    contentPadding = PaddingValues(horizontal = CONTENTS_TAB_PADDING_DP.dp, vertical = 8.dp),
                    // No check mark: three labels share a 360 dp row, and the selected fill already says which.
                    icon = {},
                    label = { TabLabel(stringResource(label)) },
                )
            }
        }
        val entries = remember(bookmarks) { contentsEntries(bookmarks) }
        when (tab) {
            TAB_BOOKMARKS -> SavedList(
                book,
                entries.bookmarks,
                stringResource(R.string.contents_bookmarks_empty),
                onOpenBookmark,
                onDeleteBookmark,
            )
            TAB_QUOTES -> SavedList(
                book,
                entries.quotes,
                stringResource(R.string.contents_quotes_empty),
                onOpenBookmark,
                onDeleteBookmark,
            )
            else -> ChapterTree(book, current, currentOffset, listen, contents, audible, onOpenEntry)
        }
    }
}

/**
 * One line, shrinking in steps down to [CONTENTS_TAB_LABEL_MIN_SP] rather than ellipsizing (§13.5: "Yer İmleri" at
 * 1.3× on 360 dp). The upper bound is the button's own label style, so a label that fits never grows.
 */
@Composable
private fun TabLabel(text: String) {
    val largest = LocalTextStyle.current.fontSize.takeIf { it.isSp } ?: MaterialTheme.typography.labelLarge.fontSize
    Text(
        text,
        maxLines = 1,
        softWrap = false,
        autoSize = TextAutoSize.StepBased(
            minFontSize = CONTENTS_TAB_LABEL_MIN_SP.sp,
            maxFontSize = largest,
            stepSize = 0.5.sp,
        ),
    )
}

/**
 * §14.1: the contents tree. Ancestors of the active entry start expanded and the list starts with that entry in
 * view; a row's text opens its entry, its chevron only expands or collapses it.
 */
@Composable
private fun ChapterTree(
    book: Book,
    current: Int,
    currentOffset: Int,
    listen: ListenState,
    contents: List<TocNode>?,
    audible: Pair<Int, Int>?,
    onOpenEntry: (chapterIndex: Int, charOffset: Int) -> Unit,
) {
    val tree = remember(contents, book.chapters) { contents ?: TocNavigation.contentsTree(book.chapters, emptyList()) }
    val numbered = remember(contents, book.chapters) { isNumberedTree(contents, book.chapters) }
    val activePath = remember(tree, current, currentOffset) { TocNavigation.activePath(tree, current, currentOffset) }
    val activeKey = tocKey(activePath)
    val waveKey = remember(tree, audible, listen.engaged) {
        audible?.takeIf { listen.engaged }?.let { (ch, off) -> tocKey(TocNavigation.activePath(tree, ch, off)) }
    }
    // Keyed on the tree's content: when `contents` arrives and replaces the loading fallback, the expansion and the
    // scroll start over for the real tree (and its active branch). Equal data hashes equally across a restore.
    key(remember(tree) { tree.hashCode() }) {
        var expanded by rememberSaveable(saver = ExpandedSaver) { mutableStateOf(initialExpanded(activePath)) }
        val rows = remember(tree, expanded) { visibleRows(tree, expanded) }
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = max(0, rowIndexFor(rows, activePath) - 2))
        LazyColumn(state = listState) {
            items(rows, key = { it.key }) { row ->
                TreeRowItem(
                    row = row,
                    // v1.4.0 polish: counted over the chapters with text, like the reader's header.
                    number = ReadableChapters.displayNumber(book.chapters, row.node.chapterIndex),
                    numbered = numbered,
                    isActive = row.key == activeKey,
                    isPlaying = row.key == waveKey,
                    onOpen = { onOpenEntry(row.node.chapterIndex, row.node.charOffset) },
                    onToggle = { expanded = if (row.isExpanded) expanded - row.key else expanded + row.key },
                )
            }
        }
    }
}

/** The expanded keys as a string list, which a `Bundle` keeps across rotation and process death. */
private val ExpandedSaver: Saver<MutableState<Set<String>>, ArrayList<String>> = Saver(
    save = { ArrayList(it.value) },
    restore = { mutableStateOf(it.toSet()) },
)

/**
 * One tree row: the text area (indented 16 dp a level) opens the entry; a parent's trailing chevron, a separate
 * 48 dp target, only toggles it. v1.3's colours: `surfaceContainerLow`, the active entry in `primary`.
 */
@Composable
private fun TreeRowItem(
    row: TreeRow,
    number: Int,
    numbered: Boolean,
    isActive: Boolean,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val node = row.node
    val title = rowTitleOrNull(node) ?: stringResource(R.string.chapter_number, number)
    // "Current chapter, Expanded": both states on the one focusable text area.
    val state = listOfNotNull(
        if (isActive) stringResource(R.string.contents_current) else null,
        when {
            !row.hasChildren -> null
            row.isExpanded -> stringResource(R.string.contents_expanded)
            else -> stringResource(R.string.contents_collapsed)
        },
    ).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().background(colors.surfaceContainerLow),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clickable(onClick = onOpen)
                .semantics { if (state.isNotEmpty()) stateDescription = state }
                .padding(
                    start = rowIndentDp(row.depth).dp,
                    end = if (row.hasChildren) 0.dp else 16.dp,
                    top = 8.dp,
                    bottom = 8.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (numbered) {
                // v1.3's leading number: 32 dp of figures plus ListItem's 16 dp gap.
                Text(
                    "$number",
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS),
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.width(48.dp),
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isActive) FontWeight.Medium else null,
                color = if (isActive) colors.primary else colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (isPlaying) {
                Icon(
                    painterResource(R.drawable.ic_graphic_eq),
                    contentDescription = stringResource(R.string.contents_playing),
                    tint = colors.primary,
                    modifier = Modifier.padding(start = 16.dp).size(20.dp),
                )
            }
        }
        if (row.hasChildren) {
            IconButton(onClick = onToggle) {
                Icon(
                    painterResource(if (row.isExpanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                    contentDescription = stringResource(
                        if (row.isExpanded) R.string.cd_toc_collapse else R.string.cd_toc_expand,
                        title,
                    ),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

/** The Bookmarks or the Quotes tab: one kind of saved sentence, in reading order, each row openable and deletable. */
@Composable
private fun SavedList(
    book: Book,
    bookmarks: List<BookmarkEntity>,
    emptyText: String,
    onOpen: (BookmarkEntity) -> Unit,
    onDelete: (BookmarkEntity) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    if (bookmarks.isEmpty()) {
        Text(
            emptyText,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 24.dp),
        )
        return
    }
    val quoteLabel = stringResource(R.string.bookmark_kind_quote)
    val bookmarkLabel = stringResource(R.string.bookmark_kind_bookmark)
    val noteLabel = stringResource(R.string.bookmark_note)
    val deleteLabel = stringResource(R.string.action_delete)
    LazyColumn {
        items(bookmarks, key = { it.id }) { item ->
            // The book's live title wins; the snapshot covers a chapter list that changed since saving.
            val chapter = book.chapters.getOrNull(item.chapterIndex)?.title?.takeIf { it.isNotBlank() }
                ?: item.chapterTitleSnapshot?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.chapter_number, ReadableChapters.displayNumber(book.chapters, item.chapterIndex))
            val kind = if (item.isQuote) quoteLabel else bookmarkLabel
            // A plain row, like the contents tree's: not the deprecated ListItem overload.
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable { onOpen(item) }
                    .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Labelled with the kind; the clickable row merges it with the sentence ("Quote, <sentence>, …").
                Icon(
                    painterResource(if (item.isQuote) R.drawable.ic_format_quote else R.drawable.ic_bookmark_filled),
                    contentDescription = kind,
                    tint = colors.primary,
                )
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        // v1.5.3: a verse sentence keeps its <br> breaks; a two-line preview reads them as spaces.
                        oneLine(item.sentenceText),
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(chapter, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    val note = item.note
                    if (!note.isNullOrBlank()) {
                        Text(
                            noteLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { onDelete(item) }) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = deleteLabel, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}
