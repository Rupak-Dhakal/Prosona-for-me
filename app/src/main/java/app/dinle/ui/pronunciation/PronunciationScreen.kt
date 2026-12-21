package app.dinle.ui.pronunciation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.data.db.PronunciationRuleEntity
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.SettingsGroup
import app.dinle.ui.common.screenMargin

private const val TAB_GLOBAL: Int = 0
private const val TAB_BOOKS: Int = 1

/** v1.2 spec §2 (M3): the pronunciation dictionary, from Settings. Global rules by language, book rules by book. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PronunciationScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: PronunciationViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                PronunciationViewModel(
                    container.pronunciationRepository,
                    container.bookRepository.observeBooks(),
                    container.speechPreview,
                )
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val allRules by vm.allRules.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(TAB_GLOBAL) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var packsOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current

    LaunchedEffect(notice) {
        val shown = notice ?: return@LaunchedEffect
        snackbar.showSnackbar(shown.text.resolve(resources))
        vm.noticeShown(shown)
    }

    val openEditor = { id: Long? ->
        editingId = id
        editorOpen = true
    }
    val rowsFor = { rules: List<PronunciationRuleEntity> ->
        rules.map<PronunciationRuleEntity, @Composable () -> Unit> { rule ->
            {
                RuleRow(
                    rule,
                    showScope = false,
                    onEdit = { openEditor(rule.id) },
                    onToggle = { vm.setEnabled(rule.id, it) },
                    onDelete = { vm.delete(rule.id) },
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.pron_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { openEditor(null) }) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.pron_add))
                    }
                    // v1.4.1 §3.4: the starter packs stay reachable once the dictionary has rules.
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.pron_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.pron_pack_action)) },
                                onClick = {
                                    menuOpen = false
                                    packsOpen = true
                                },
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = screenMargin())
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 24.dp),
        ) {
            val tabs = listOf(R.string.pron_tab_global, R.string.pron_tab_books)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                tabs.forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = tab == i,
                        onClick = { tab = i },
                        shape = SegmentedButtonDefaults.itemShape(i, tabs.size),
                        label = { Text(stringResource(label)) },
                    )
                }
            }

            if (tab == TAB_GLOBAL) {
                if (!state.hasGlobalRules) {
                    EmptyText(stringResource(R.string.pron_empty_global))
                    StarterPackButtons(state.starterPacks, vm::importStarterPack)
                } else {
                    state.global.forEach { group ->
                        LanguageSection(stringResource(globalGroupTitle(group.language)), group.rules, rowsFor)
                    }
                }
            } else {
                if (state.byBook.isEmpty()) {
                    EmptyText(stringResource(R.string.pron_empty_books))
                } else {
                    state.byBook.forEach { group ->
                        SectionTitle(group.book.title)
                        SettingsGroup(rowsFor(group.rules))
                    }
                }
            }
        }
    }

    if (packsOpen) {
        val close = { packsOpen = false }
        DinleSheet(title = stringResource(R.string.pron_pack_action), onDismiss = close) {
            StarterPackSheetContent(state.starterPacks) { pack ->
                vm.importStarterPack(pack)
                close()
            }
        }
    }

    if (editorOpen) {
        val close = {
            editorOpen = false
            editingId = null
        }
        val editing = editingId?.let { id -> allRules.firstOrNull { it.id == id } }
        DinleSheet(
            title = stringResource(if (editingId == null) R.string.pron_add_title else R.string.pron_edit_title),
            onDismiss = close,
        ) {
            val draft = rememberSaveable(editingId, saver = RuleDraftState.Saver) {
                RuleDraftState.create(editing, RuleScope(null, BookLanguage.TR), sampleText = null)
            }
            RuleEditor(
                draft = draft,
                picker = ScopePicker.Library(state.books),
                vm = vm,
                rules = allRules,
                onSaved = close,
                onCancel = close,
            )
        }
    }
}

@Composable
private fun LanguageSection(
    title: String,
    rules: List<PronunciationRuleEntity>,
    rowsFor: (List<PronunciationRuleEntity>) -> List<@Composable () -> Unit>,
) {
    SectionTitle(title)
    Text(
        pluralStringResource(R.plurals.pron_rule_count, rules.size, rules.size),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    if (rules.isNotEmpty()) SettingsGroup(rowsFor(rules))
}

@Composable
internal fun EmptyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
    )
}
