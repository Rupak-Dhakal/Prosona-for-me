package app.dinle.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.core.model.Book
import app.dinle.core.model.BookId
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.ReadingPosition
import app.dinle.core.pdf.PdfRejection
import app.dinle.core.tts.PlaybackController
import app.dinle.data.BookRepository
import app.dinle.data.InstalledModel
import app.dinle.data.LibraryViewMode
import app.dinle.data.PositionRepository
import app.dinle.data.SettingsRepository
import app.dinle.data.repository.LibraryBook
import app.dinle.data.repository.Shelf
import app.dinle.data.repository.ShelfRepository
import app.dinle.data.repository.ShelfResult
import app.dinle.domain.library.BookProgress
import app.dinle.domain.library.ShelfFilter
import app.dinle.domain.library.ShelfQuery
import app.dinle.domain.library.ShelfStatus
import app.dinle.domain.library.StatusFilter
import app.dinle.importer.EpubImporter
import app.dinle.importer.ImportResult
import app.dinle.playback.endSessionFor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [started]: the book has a saved position, so its label is a percent rather than "New". */
data class LibraryItem(
    val book: Book,
    val progressPercent: Int,
    val started: Boolean,
    val status: ShelfStatus,
    val shelfIds: Set<Long>,
    val estimatedChars: Long,
    /** v1.3: restored from a backup, its EPUB not on this phone yet. Never opened in the reader; tapping links it. */
    val epubMissing: Boolean = false,
)

/** A snackbar to show, resolved to text by the screen. */
sealed interface LibraryMessage {
    data object Duplicate : LibraryMessage
    /** [detail] is the EPUB parser's own (English) reason, wrapped in `library_import_failed`. */
    data class ImportFailed(val detail: String) : LibraryMessage

    /** v1.6: a PDF that cannot be read aloud (encrypted, corrupted, scanned), with its own message. */
    data class PdfRejected(val reason: PdfRejection) : LibraryMessage

    /** v1.3: a pending book's EPUB was linked from its sheet. */
    data object Linked : LibraryMessage

    data class FolderSynced(val added: Int, val failed: Int) : LibraryMessage
}

enum class ShelfNameError { BLANK, DUPLICATE }

/** A rejected shelf name. [shelfId] is the shelf being renamed, or null for the create field. */
data class ShelfEditError(val shelfId: Long?, val error: ShelfNameError)

data class LibraryUiState(
    /** What the chips and search leave visible. */
    val items: List<LibraryItem> = emptyList(),
    /** Every book, unfiltered: sheets look books up here so a status change never closes them. */
    val library: List<LibraryItem> = emptyList(),
    val shelves: List<Shelf> = emptyList(),
    /** Books per shelf id, over the whole library. */
    val shelfCounts: Map<Long, Int> = emptyMap(),
    val query: ShelfQuery = ShelfQuery(),
    val viewMode: LibraryViewMode = LibraryViewMode.COVERS,
    val importing: Boolean = false,
    val message: LibraryMessage? = null,
    val hasVoices: Boolean = true,
    val shelfError: ShelfEditError? = null,
) {
    /** Tells "empty library" from "no results". */
    val totalBooks: Int get() = library.size
}

private data class LibraryData(
    val items: List<LibraryItem>,
    val library: List<LibraryItem>,
    val shelves: List<Shelf>,
    val query: ShelfQuery,
    val viewMode: LibraryViewMode,
)

private data class LibraryFlags(
    val importing: Boolean,
    val message: LibraryMessage?,
    val hasVoices: Boolean,
    val shelfError: ShelfEditError?,
)

class LibraryViewModel(
    private val books: BookRepository,
    positions: PositionRepository,
    private val shelves: ShelfRepository,
    private val settings: SettingsRepository,
    private val importer: EpubImporter,
    models: Flow<List<InstalledModel>>,
    /** Deleting the book being listened to ends its session first ([delete]). */
    private val playback: PlaybackController,
) : ViewModel() {
    private val importing = MutableStateFlow(false)
    private val message = MutableStateFlow<LibraryMessage?>(null)
    private val query = MutableStateFlow(ShelfQuery())
    private val shelfError = MutableStateFlow<ShelfEditError?>(null)

    private val library: Flow<List<LibraryItem>> =
        combine(books.observeLibrary(shelves.observeMemberships()), positions.observeAll()) { list, saved ->
            list.map { it.toItem(saved[it.book.id]) }
        }

    private val data: Flow<LibraryData> = combine(
        library,
        shelves.observeShelves(),
        query,
        settings.settings.map { it.libraryViewMode }.distinctUntilChanged(),
    ) { all, shelfList, q, mode ->
        val visible = ShelfFilter.apply(
            all, q,
            title = { it.book.title },
            author = { it.book.author },
            status = { it.status },
            shelfIds = { it.shelfIds },
        )
        LibraryData(visible, all, shelfList, q, mode)
    }

    private val flags: Flow<LibraryFlags> = combine(
        importing,
        message,
        models.map { it.isNotEmpty() }.distinctUntilChanged(),
        shelfError,
    ) { busy, msg, hasVoices, error -> LibraryFlags(busy, msg, hasVoices, error) }

    val state: StateFlow<LibraryUiState> = combine(data, flags) { d, f ->
        LibraryUiState(
            items = d.items,
            library = d.library,
            shelves = d.shelves,
            shelfCounts = d.library.flatMap { it.shelfIds }.groupingBy { it }.eachCount(),
            query = d.query,
            viewMode = d.viewMode,
            importing = f.importing,
            message = f.message,
            hasVoices = f.hasVoices,
            shelfError = f.shelfError,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setSearchText(text: String) {
        query.update { it.copy(text = text) }
    }

    fun setStatusFilter(status: StatusFilter) {
        query.update { it.copy(status = status) }
    }

    /** "All" means the whole library: no status and no shelf. */
    fun showAll() {
        query.update { it.copy(status = StatusFilter.ALL, shelfId = null) }
    }

    /** One shelf at a time: tapping the selected shelf clears it. */
    fun toggleShelfFilter(id: Long) {
        query.update { it.copy(shelfId = if (it.shelfId == id) null else id) }
    }

    fun setViewMode(mode: LibraryViewMode) {
        viewModelScope.launch { settings.update { it.copy(libraryViewMode = mode) } }
    }

    fun setStatus(id: BookId, status: ShelfStatus) {
        viewModelScope.launch { books.setStatus(id, status) }
    }

    fun setBookShelves(id: BookId, shelfIds: Set<Long>) {
        viewModelScope.launch { shelves.setBookShelves(id, shelfIds) }
    }

    /** [onDone] runs only when the shelf was created, so the screen can empty its field. */
    fun createShelf(name: String, onDone: () -> Unit) {
        viewModelScope.launch { handle(shelves.create(name), shelfId = null, onDone) }
    }

    fun renameShelf(id: Long, name: String, onDone: () -> Unit) {
        viewModelScope.launch { handle(shelves.rename(id, name), shelfId = id, onDone) }
    }

    fun deleteShelf(id: Long) {
        // A filter on a shelf that no longer exists would show an empty library with no chip to undo it.
        query.update { if (it.shelfId == id) it.copy(shelfId = null) else it }
        shelfError.update { if (it?.shelfId == id) null else it }
        viewModelScope.launch { shelves.delete(id) }
    }

    fun clearShelfError() {
        shelfError.value = null
    }

    fun import(uri: Uri) {
        if (importing.value) return
        viewModelScope.launch {
            importing.value = true
            message.value = when (val result = importer.import(uri)) {
                is ImportResult.Imported, is ImportResult.Rehydrated -> null
                is ImportResult.Duplicate -> LibraryMessage.Duplicate
                is ImportResult.Failed -> LibraryMessage.ImportFailed(result.reason)
                is ImportResult.Rejected -> LibraryMessage.PdfRejected(result.reason)
            }
            importing.value = false
        }
    }

    /** Imports every book [list] finds; books already in the library are skipped by the importer. */
    fun importAll(list: () -> List<Uri>) {
        if (importing.value) return
        importing.value = true
        viewModelScope.launch {
            var added = 0
            var failed = 0
            try {
                val uris = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { list() }
                for (uri in uris) {
                    when (importer.import(uri)) {
                        is ImportResult.Imported, is ImportResult.Rehydrated -> added++
                        is ImportResult.Duplicate -> Unit
                        is ImportResult.Failed, is ImportResult.Rejected -> failed++
                    }
                }
                message.value = LibraryMessage.FolderSynced(added, failed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = LibraryMessage.ImportFailed("could not read the folder, choose it again")
            } finally {
                importing.value = false
            }
        }
    }

    fun delete(id: BookId) {
        viewModelScope.launch {
            // The book being listened to (or paused): stop it first, or the engine keeps speaking a book that is gone
            // and its next saved place fails the foreign key.
            playback.endSessionFor(id)
            importer.delete(id)
        }
    }

    fun setLanguage(id: BookId, language: BookLanguage) {
        viewModelScope.launch {
            // To or from Hindi or Arabic the text itself changes: a session on the old text ends first, so its place is saved and moves.
            if (books.book(id)?.let { EpubImporter.changesText(it.language, language) } == true) playback.endSessionFor(id)
            importer.setLanguage(id, language)
        }
    }

    /** The pending sheet linked its book and closed; the snackbar says so. */
    fun linked() {
        message.value = LibraryMessage.Linked
    }

    fun messageShown() {
        message.value = null
    }

    private fun handle(result: ShelfResult, shelfId: Long?, onDone: () -> Unit) {
        shelfError.value = when (result) {
            is ShelfResult.Ok -> null
            ShelfResult.Blank -> ShelfEditError(shelfId, ShelfNameError.BLANK)
            ShelfResult.Duplicate -> ShelfEditError(shelfId, ShelfNameError.DUPLICATE)
        }
        if (result is ShelfResult.Ok) onDone()
    }

    private fun LibraryBook.toItem(position: ReadingPosition?): LibraryItem = LibraryItem(
        book = book,
        progressPercent = BookProgress.displayPercent(bookPercent(book, position), status),
        // A book marked finished before it was opened has no position but still reads 100%, not "New".
        started = position != null || status == ShelfStatus.FINISHED,
        status = status,
        shelfIds = shelfIds,
        estimatedChars = estimatedChars,
        epubMissing = epubMissing,
    )
}
