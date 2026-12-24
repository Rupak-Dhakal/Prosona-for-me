package app.dinle.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.R
import app.dinle.core.model.BookId
import app.dinle.data.LibraryViewMode
import app.dinle.ui.common.BOOK_IMPORT_TYPES
import app.dinle.ui.common.NoVoicesBanner
import app.dinle.ui.common.ConfirmRemoveDialog
import app.dinle.ui.common.messageRes
import app.dinle.ui.common.screenMargin
import app.dinle.ui.nav.Navigator
import app.dinle.ui.nav.Route
import app.dinle.ui.theme.LocalPalette

/** Room for the FAB under the last row. */
private val FAB_CLEARANCE = 96.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(container: AppContainer, navigator: Navigator) {
    val vm: LibraryViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                LibraryViewModel(
                    container.bookRepository, container.positionRepository,
                    container.shelfRepository, container.settingsRepository,
                    container.epubImporter,
                    container.modelRepository.observeModels(),
                    container.playback,
                )
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::import) }
    val addBook = { if (!state.importing) picker.launch(BOOK_IMPORT_TYPES) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("folder_sync", android.content.Context.MODE_PRIVATE) }
    var folder by rememberSaveable { mutableStateOf(prefs.getString("uri", null)) }
    val syncFolder = { uri: android.net.Uri -> vm.importAll { booksInFolder(context.contentResolver, uri) } }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            prefs.edit().putString("uri", uri.toString()).apply()
            folder = uri.toString()
            syncFolder(uri)
        }
    }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var searching by rememberSaveable { mutableStateOf(false) }
    // Ids as strings: rememberSaveable keeps them across process death without a custom Saver.
    var optionsFor by rememberSaveable { mutableStateOf<String?>(null) }
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    // v1.3: the pending book whose link sheet is open.
    var pendingFor by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfManager by rememberSaveable { mutableStateOf(false) }
    var focusCreate by rememberSaveable { mutableStateOf(false) }

    val closeSearch = {
        vm.setSearchText("")
        searching = false
    }
    val openShelfManager = { create: Boolean ->
        vm.clearShelfError()
        focusCreate = create
        shelfManager = true
    }
    // v1.3 spec §4.2: a pending book has no EPUB to read, so a tap offers to link one instead of opening the reader.
    val openBook = { item: LibraryItem ->
        if (item.epubMissing) pendingFor = item.book.id.value else navigator.push(Route.Reader(item.book.id))
    }

    // Declared after MainShell's handler, so while searching back closes search before it switches tabs.
    BackHandler(enabled = searching) { closeSearch() }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(
            when (message) {
                LibraryMessage.Duplicate -> resources.getString(R.string.library_duplicate)
                is LibraryMessage.ImportFailed -> resources.getString(R.string.library_import_failed, message.detail)
                is LibraryMessage.PdfRejected -> resources.getString(message.reason.messageRes())
                LibraryMessage.Linked -> resources.getString(R.string.pending_link_done)
                is LibraryMessage.FolderSynced -> "Added ${message.added} books, ${message.failed} failed"
            },
        )
        vm.messageShown()
    }

    Scaffold(
        // The single-row search bar does not collapse, so it takes no part in the large bar's scrolling.
        modifier = if (searching) Modifier else Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LibraryTopBar(
                searching = searching,
                searchText = state.query.text,
                viewMode = state.viewMode,
                scrollBehavior = scrollBehavior,
                onOpenSearch = { searching = true },
                onSearchText = vm::setSearchText,
                onCloseSearch = closeSearch,
                onToggleView = {
                    vm.setViewMode(if (state.viewMode == LibraryViewMode.SPINES) LibraryViewMode.COVERS else LibraryViewMode.SPINES)
                },
                onVoices = { navigator.push(Route.Models) },
                onSettings = { navigator.push(Route.Settings) },
            )
        },
        floatingActionButton = {
            androidx.compose.foundation.layout.Row {
                val saved = folder
                androidx.compose.material3.FilledTonalButton(
                    onClick = { if (saved == null) folderPicker.launch(null) else syncFolder(android.net.Uri.parse(saved)) },
                    enabled = !state.importing,
                ) { androidx.compose.material3.Text(if (saved == null) "Add folder" else "Sync") }
                if (saved != null) {
                    androidx.compose.material3.TextButton(onClick = { folderPicker.launch(null) }, enabled = !state.importing) {
                        androidx.compose.material3.Text("Folder")
                    }
                }
                if (state.totalBooks > 0) AddBookFab(state.importing, addBook)
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val banner: (@Composable () -> Unit)? = if (state.hasVoices) {
            null
        } else {
            { NoVoicesBanner(onGetVoices = { navigator.push(Route.Models) }) }
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.totalBooks > 0) {
                FilterChipRow(
                    query = state.query,
                    shelves = state.shelves,
                    onAll = vm::showAll,
                    onStatus = vm::setStatusFilter,
                    onShelf = vm::toggleShelfFilter,
                    onNewShelf = { openShelfManager(true) },
                    onManageShelves = { openShelfManager(false) },
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            Box(Modifier.weight(1f)) {
                when {
                    state.totalBooks == 0 || state.items.isEmpty() -> MessageColumn(banner) {
                        if (state.totalBooks == 0) EmptyShelf(state.importing, addBook) else NoResults()
                    }
                    state.viewMode == LibraryViewMode.SPINES -> SpineShelf(
                        items = state.items,
                        contentPadding = PaddingValues(top = 8.dp, bottom = FAB_CLEARANCE),
                        header = banner,
                        onOpen = openBook,
                        onOptions = { optionsFor = it.book.id.value },
                    )
                    else -> CoverGrid(
                        items = state.items,
                        header = banner,
                        onOpen = openBook,
                        onOptions = { optionsFor = it.book.id.value },
                    )
                }
            }
        }
    }

    // Looked up in the whole library, so changing the status under an active filter does not close the sheet.
    state.library.firstOrNull { it.book.id.value == optionsFor }?.let { item ->
        BookOptionsSheet(
            item = item,
            shelves = state.shelves,
            onDismiss = { optionsFor = null },
            onOpen = {
                optionsFor = null
                openBook(item)
            },
            onStatus = { vm.setStatus(item.book.id, it) },
            onShelves = { vm.setBookShelves(item.book.id, it) },
            onNewShelf = {
                optionsFor = null
                openShelfManager(true)
            },
            onLanguage = { vm.setLanguage(item.book.id, it) },
            onRemove = {
                optionsFor = null
                removeId = item.book.id.value
            },
        )
    }

    if (shelfManager) {
        ShelfManagerSheet(
            shelves = state.shelves,
            counts = state.shelfCounts,
            error = state.shelfError,
            focusCreate = focusCreate,
            onDismiss = {
                shelfManager = false
                vm.clearShelfError()
            },
            onCreate = vm::createShelf,
            onRename = vm::renameShelf,
            onDelete = vm::deleteShelf,
            onEditStarted = vm::clearShelfError,
        )
    }

    state.library.firstOrNull { it.book.id.value == removeId }?.let { item ->
        val confirm = {
            removeId = null
            vm.delete(item.book.id)
        }
        if (item.epubMissing) {
            // Spec §4.4: say what happens to a pending book's quotes and rules.
            PendingDeleteDialog(onConfirm = confirm, onDismiss = { removeId = null })
        } else {
            ConfirmRemoveDialog(
                title = stringResource(R.string.dialog_remove_title, item.book.title),
                body = stringResource(R.string.library_remove_body),
                onConfirm = confirm,
                onDismiss = { removeId = null },
            )
        }
    }

    pendingFor?.let { id ->
        PendingBookSheet(
            container = container,
            bookId = BookId(id),
            onDismiss = { pendingFor = null },
            onLinked = {
                pendingFor = null
                vm.linked()
            },
        )
    }
}

@Composable
private fun CoverGrid(
    items: List<LibraryItem>,
    header: (@Composable () -> Unit)?,
    onOpen: (LibraryItem) -> Unit,
    onOptions: (LibraryItem) -> Unit,
) {
    val margin = screenMargin()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(96.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = margin, end = margin, top = 8.dp, bottom = FAB_CLEARANCE),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (header != null) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) { header() }
        }
        items(items, key = { it.book.id.value }) { item ->
            BookCard(item = item, onOpen = { onOpen(item) }, onOptions = { onOptions(item) })
        }
    }
}

/** The empty and no-results states, scrollable so they never clip at large font sizes. */
@Composable
private fun MessageColumn(banner: (@Composable () -> Unit)?, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = screenMargin(), end = screenMargin(), top = 8.dp, bottom = FAB_CLEARANCE),
    ) {
        banner?.invoke()
        content()
    }
}

@Composable
private fun AddBookFab(importing: Boolean, onClick: () -> Unit) {
    val light = LocalPalette.current.isLight
    ExtendedFloatingActionButton(
        text = { Text(stringResource(if (importing) R.string.library_adding else R.string.library_add_book)) },
        icon = {
            if (importing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            } else {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            }
        },
        // A taps-ignoring FAB while an import runs, as the old disabled buttons did.
        onClick = { if (!importing) onClick() },
        // §6.3: a shadow only in light palettes.
        elevation = if (light) {
            FloatingActionButtonDefaults.elevation(3.dp, 3.dp, 3.dp, 3.dp)
        } else {
            FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
        },
    )
}

/** EPUB and PDF files under [tree], subfolders included (Calibre's Author/Title layout). A PDF beside an EPUB is skipped. */
private fun booksInFolder(resolver: android.content.ContentResolver, tree: android.net.Uri): List<android.net.Uri> {
    val found = mutableListOf<android.net.Uri>()
    fun walk(dirId: String) {
        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        val columns = arrayOf(
            android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val files = mutableListOf<Pair<String, String>>()
        val dirs = mutableListOf<String>()
        checkNotNull(resolver.query(children, columns, null, null, null)).use { c ->
            while (c.moveToNext()) {
                if (c.getString(2) == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                    dirs.add(c.getString(0))
                } else {
                    files.add(c.getString(0) to c.getString(1).lowercase())
                }
            }
        }
        val epubs = files.filter { it.second.endsWith(".epub") }
        val chosen = epubs.ifEmpty { files.filter { it.second.endsWith(".pdf") } }
        chosen.forEach { found.add(android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, it.first)) }
        dirs.forEach { walk(it) }
    }
    walk(android.provider.DocumentsContract.getTreeDocumentId(tree))
    return found
}
