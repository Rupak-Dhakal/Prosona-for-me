package app.dinle.ui.models

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.BuildConfig
import app.dinle.R
import app.dinle.core.tts.EngineKind
import app.dinle.data.InstalledModel
import app.dinle.ui.common.ConfirmRemoveDialog
import app.dinle.ui.common.IconMedallion
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.SettingsGroup
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.common.screenMargin
import app.dinle.ui.theme.CardShape
import app.dinle.ui.theme.LocalPalette
import app.dinle.ui.theme.TABULAR_NUMS
import java.util.Locale
import kotlinx.coroutines.launch

/** Offline by construction: models come from the user's files; this link only opens the browser. */
private const val MODELS_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models"

// "*/*" too: providers rarely know a MIME type for .tar.bz2.
private val ARCHIVE_TYPES = arrayOf("application/x-bzip2", "application/zip", "*/*")

/** The Voices screen (D6: the code keeps the name Models). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: ModelsViewModel = viewModel(
        factory = viewModelFactory {
            initializer { ModelsViewModel(container.modelRepository, container.modelImporter, container.engineManager) }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var addSheet by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<InstalledModel?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importArchive) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::importFolder) }

    LaunchedEffect(state.message) {
        val rejection = state.message ?: return@LaunchedEffect
        val reason = resources.getString(rejectionText(rejection), *rejectionArgs(rejection))
        // Long: the unknown-language reason names every supported language.
        snackbar.showSnackbar(resources.getString(R.string.voices_not_added, reason), duration = SnackbarDuration.Long)
        vm.messageShown()
    }
    val openDownloadPage: () -> Unit = {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, MODELS_URL.toUri()))
        } catch (_: ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar(resources.getString(R.string.voices_no_browser)) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.voices_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        floatingActionButton = { AddVoiceFab(state.importing) { addSheet = true } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val margin = screenMargin()
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = margin, end = margin, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.importing) item(key = "progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (state.models.isEmpty()) {
                item(key = "empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        IconMedallion(R.drawable.ic_graphic_eq, size = 72.dp)
                        Text(
                            stringResource(R.string.voices_empty),
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                }
            }
            item(key = "intro") { IntroCard(startExpanded = state.models.isEmpty(), onOpenDownload = openDownloadPage) }
            listOf(EngineKind.QUALITY to R.string.voices_group_quality, EngineKind.ECO to R.string.voices_group_eco).forEach { (kind, title) ->
                val group = state.models.filter { it.kind == kind }
                if (group.isNotEmpty()) {
                    item(key = "group-$kind") {
                        Column {
                            SectionTitle(stringResource(title))
                            SettingsGroup(group.map { model -> { ModelRow(model, onRemove = { removing = model }) } })
                        }
                    }
                }
            }
            if (BuildConfig.DEBUG) {
                item(key = "debug") { DebugPanel(state, vm) }
            }
        }
    }

    if (addSheet) {
        AddVoiceSheet(
            onFile = { addSheet = false; filePicker.launch(ARCHIVE_TYPES) },
            onFolder = { addSheet = false; folderPicker.launch(null) },
            onDismiss = { addSheet = false },
        )
    }

    removing?.let { model ->
        ConfirmRemoveDialog(
            title = stringResource(R.string.dialog_remove_title, model.displayName),
            body = stringResource(R.string.voices_remove_body, formatMb(model.sizeBytes)),
            onConfirm = { removing = null; vm.delete(model) },
            onDismiss = { removing = null },
        )
    }

    state.license?.let { notice ->
        AlertDialog(
            onDismissRequest = vm::licenseShown,
            modifier = Modifier.readInLayoutDirection(),
            confirmButton = { TextButton(onClick = vm::licenseShown) { Text(stringResource(R.string.action_ok)) } },
            title = { Text(stringResource(R.string.voices_licence_title, notice.modelName)) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            text = {
                // Licence texts stay as published, in English (D12).
                Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) { Text(notice.text) }
            },
        )
    }
}

@Composable
private fun AddVoiceFab(importing: Boolean, onClick: () -> Unit) {
    val light = LocalPalette.current.isLight
    ExtendedFloatingActionButton(
        text = { Text(stringResource(if (importing) R.string.voices_adding else R.string.voices_add)) },
        icon = {
            if (importing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
            } else {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            }
        },
        onClick = { if (!importing) onClick() },
        elevation = if (light) {
            FloatingActionButtonDefaults.elevation(3.dp, 3.dp, 3.dp, 3.dp)
        } else {
            FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp)
        },
    )
}

@Composable
private fun IntroCard(startExpanded: Boolean, onOpenDownload: () -> Unit) {
    var expanded by rememberSaveable(startExpanded) { mutableStateOf(startExpanded) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = CardShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.voices_intro_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Icon(painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more), contentDescription = null)
            }
            if (expanded) {
                // Grows with the font scale, so the figure's 16 sp line still fits the disc at 200%.
                val disc = maxOf(28.dp, with(LocalDensity.current) { 16.sp.toDp() } + 4.dp)
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    listOf(R.string.voices_step_1, R.string.voices_step_2, R.string.voices_step_3).forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.Top) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(disc)) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "${i + 1}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Text(stringResource(step), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp, top = 4.dp))
                        }
                    }
                    FilledTonalButton(onClick = onOpenDownload) {
                        Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.voices_open_download), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelRow(model: InstalledModel, onRemove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lighter = model.kind == EngineKind.ECO
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        // The same icon and tint as the voice pill in the reader's dock, so a pack is recognised there.
        IconMedallion(
            if (lighter) R.drawable.ic_eco else R.drawable.ic_spark,
            containerColor = if (lighter) colors.tertiaryContainer else colors.secondaryContainer,
            contentColor = if (lighter) colors.onTertiaryContainer else colors.onSecondaryContainer,
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(model.displayName, style = MaterialTheme.typography.titleSmall)
            val languages = model.languages.sortedBy { it.ordinal }.joinToString(" ") { it.tag.uppercase() }
            val speakers = if (model.voiceCount > 1) " · " + pluralStringResource(R.plurals.voices_speakers, model.voiceCount, model.voiceCount) else ""
            Text(
                "$languages · ${formatMb(model.sizeBytes)}$speakers",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Licence names are model data and stay as imported (D12).
            Text(model.licenseName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.cd_remove_voice, model.displayName))
        }
    }
}

/** Debug builds only: the Phase 3 voice test, collapsed so it stays out of the way. */
@Composable
private fun DebugPanel(state: ModelsUiState, vm: ModelsViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = CardShape, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { open = !open }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.voices_debug_title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Icon(painterResource(if (open) R.drawable.ic_expand_less else R.drawable.ic_expand_more), contentDescription = null)
            }
            if (open) VoiceTestPanel(state.voiceTest, state.models, vm)
        }
    }
}

internal fun formatMb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
