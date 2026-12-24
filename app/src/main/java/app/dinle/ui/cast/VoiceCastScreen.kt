package app.dinle.ui.cast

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinle.R
import app.dinle.core.cast.CastStyle
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.model.BookLanguage
import app.dinle.data.cast.CastCharacter
import app.dinle.tts.PreviewAvailability
import app.dinle.ui.common.IconMedallion
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.settings.SettingsSwitchRow
import app.dinle.ui.theme.CardShape

/** The narrator's row id in the voice picker: no character has a negative id. */
private const val NARRATOR = -1L

/**
 * v1.5.0 spec §4: one book's voice cast, full screen over the reader (a dialog, so the hand-rolled Navigator and the
 * reader underneath stay exactly as they are). Every change is written at once; a playing book hears it from its
 * current sentence.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceCastScreen(vm: VoiceCastViewModel, onDismiss: () -> Unit) {
    val ui by vm.state.collectAsStateWithLifecycle()
    val previewing by vm.previewing.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf<Long?>(null) }
    var merging by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.analyzeIfNeeded() }
    val close = {
        vm.endPreviews()
        onDismiss()
    }
    val language = ui.cast?.language ?: BookLanguage.EN
    val canPreview = ui.preview == PreviewAvailability.READY

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().readInLayoutDirection(), color = MaterialTheme.colorScheme.surface) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                topBar = {
                    TopAppBar(
                        title = { Text(stringResource(R.string.cast_title), style = MaterialTheme.typography.titleLarge) },
                        navigationIcon = {
                            IconButton(onClick = close) {
                                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                            }
                        },
                        actions = {
                            Box {
                                IconButton(onClick = { menuOpen = true }) {
                                    Icon(painterResource(R.drawable.ic_more_vert), contentDescription = stringResource(R.string.cast_more_options))
                                }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.cast_reanalyze)) },
                                        onClick = {
                                            menuOpen = false
                                            vm.reanalyze()
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.cast_reset)) },
                                        onClick = {
                                            menuOpen = false
                                            confirmReset = true
                                        },
                                    )
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                    )
                },
            ) { padding ->
                LazyColumn(
                    Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                ) {
                    item { ModeSection(ui, vm::setMode) }
                    ui.personaFallback?.let { fallback -> item { FallbackNote(fallback) } }
                    if (ui.cast?.style == CastStyle.DRAMA) {
                        item {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = CardShape, modifier = Modifier.padding(top = 16.dp)) {
                                SettingsSwitchRow(
                                    stringResource(R.string.cast_skip_cues),
                                    stringResource(R.string.cast_skip_cues_help),
                                    ui.effectiveSkipCues,
                                    vm::setSkipCues,
                                )
                            }
                        }
                    }
                    item { PreviewNotice(ui.preview) }
                    item { SectionTitle(stringResource(R.string.cast_narrator)) }
                    item {
                        CastRow(
                            name = stringResource(R.string.cast_narrator),
                            detail = stringResource(if (ui.cast?.narrator != null) R.string.cast_your_pick else R.string.cast_narrator_default),
                            voiceId = ui.narratorVoice,
                            previewing = previewing == ui.narratorVoice,
                            canPreview = canPreview,
                            onPick = { picking = NARRATOR },
                            onPreview = { vm.preview(ui.narratorVoice, null) },
                            onMerge = null,
                            hint = if (ui.narratorNotRecommended) stringResource(R.string.cast_narrator_not_recommended) else null,
                        )
                    }
                    item { SectionTitle(stringResource(R.string.cast_characters)) }
                    if (ui.characters.isEmpty()) {
                        item {
                            EmptyCast(stringResource(if (ui.analyzing || ui.cast == null) R.string.cast_empty_analyzing else R.string.cast_empty_none))
                        }
                    }
                    items(ui.characters, key = { it.id }) { c ->
                        CastRow(
                            name = c.name,
                            detail = characterDetail(c),
                            voiceId = c.voiceId ?: 0,
                            previewing = previewing == c.voiceId,
                            canPreview = canPreview,
                            onPick = { picking = c.id },
                            onPreview = { vm.preview(c.voiceId ?: 0, c.name) },
                            onMerge = if (ui.characters.size > 1) ({ merging = c.id }) else null,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
            }
        }

        picking?.let { id ->
            val character = ui.characters.firstOrNull { it.id == id }
            if (id == NARRATOR || character != null) {
                VoicePickerDialog(
                    title = stringResource(R.string.cast_pick_voice_title, character?.name ?: stringResource(R.string.cast_narrator)),
                    language = language,
                    selected = if (character != null) character.voiceId else ui.cast?.narrator?.voiceId,
                    defaultVoice = if (character == null) ui.defaultNarratorVoice else null,
                    previewing = previewing,
                    canPreview = canPreview,
                    onPick = { voice ->
                        if (character != null) vm.setCharacterVoice(character.id, voice ?: 0) else vm.setNarratorVoice(voice)
                    },
                    onPreview = { voice -> vm.preview(voice, character?.name) },
                    onMerge = if (character != null && ui.characters.size > 1) ({ picking = null; merging = character.id }) else null,
                    onDismiss = { picking = null },
                )
            } else {
                picking = null
            }
        }
        merging?.let { id ->
            val from = ui.characters.firstOrNull { it.id == id }
            if (from != null) {
                MergeDialog(
                    from = from,
                    candidates = ui.characters.filter { it.id != id },
                    onMerge = { into ->
                        merging = null
                        vm.merge(from.id, into.id)
                    },
                    onDismiss = { merging = null },
                )
            } else {
                merging = null
            }
        }
        if (confirmReset) {
            ResetDialog(
                onConfirm = {
                    confirmReset = false
                    vm.reset()
                },
                onDismiss = { confirmReset = false },
            )
        }
    }
}

/**
 * A4: Sona | Persona | Use default. With no distinct dialogue found (State 3, read from the analysis, even when locked
 * characters remain) Persona is greyed out and a book still set to it shows as Sona, which is what is heard.
 */
@Composable
private fun ModeSection(ui: VoiceCastUi, onPick: (VoiceCastMode) -> Unit) {
    val noCast = ui.personaAvailability == PersonaAvailability.NO_DISTINCT_CAST
    val shown = if (noCast && ui.mode == VoiceCastMode.MULTI_VOICE) VoiceCastMode.SINGLE_VOICE else ui.mode
    Column(Modifier.padding(top = 8.dp)) {
        VoiceModeSegments(shown, onPick, includeDefault = true, personaEnabled = !noCast)
        Text(
            when (shown) {
                VoiceCastMode.INHERIT -> stringResource(R.string.cast_mode_default_help, modeName(ui.defaultMode))
                VoiceCastMode.SINGLE_VOICE -> stringResource(R.string.cast_mode_single_help)
                VoiceCastMode.MULTI_VOICE -> stringResource(R.string.cast_mode_multi_help)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (noCast) {
            Text(
                stringResource(R.string.narration_no_cast),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** No characters (yet): a card like the ones that would be listed, so the section does not end in loose text. */
@Composable
private fun EmptyCast(text: String) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconMedallion(R.drawable.ic_graphic_eq, containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant)
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(start = 16.dp),
            )
        }
    }
}

/** The lighter voice is reading, so this book's cast waits for the main voice: said once, without blocking anything. */
@Composable
private fun FallbackNote(fallback: PersonaFallback) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CardShape, modifier = Modifier.padding(top = 16.dp).fillMaxWidth()) {
        Text(
            stringResource(fallback.noteRes()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun PreviewNotice(preview: PreviewAvailability) {
    val text = when (preview) {
        PreviewAvailability.READY -> return
        PreviewAvailability.BUSY -> R.string.cast_preview_busy
        PreviewAvailability.NO_VOICE -> R.string.cast_preview_no_voice
    }
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp),
    )
}

@Composable
private fun characterDetail(c: CastCharacter): String {
    val parts = buildList {
        add(traitBadge(c.gender, c.ageTone))
        add(pluralStringResource(R.plurals.cast_line_count, c.utteranceCount, c.utteranceCount))
        if (c.isUserLocked) add(stringResource(R.string.cast_your_pick))
    }
    return parts.joinToString(" · ")
}

/**
 * One voice of the cast: a card at least 56 dp tall whose text wraps at any font size. For TalkBack it is one group
 * (name, details, voice); a double tap changes the voice, and preview and "Merge into…" are its labelled actions.
 */
@Composable
private fun CastRow(
    name: String,
    detail: String,
    voiceId: Int,
    previewing: Boolean,
    canPreview: Boolean,
    onPick: () -> Unit,
    onPreview: () -> Unit,
    onMerge: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** A short caption under the detail (a voice not recommended for the book's language); the row stays tappable. */
    hint: String? = null,
) {
    val previewLabel = stringResource(R.string.cast_preview_voice, name)
    val mergeLabel = stringResource(R.string.cast_merge)
    val changeLabel = stringResource(R.string.cast_change_voice)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = CardShape,
        // The voice being heard right now is outlined; the outline takes no room, so no row moves.
        border = if (previewing) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .clickable(onClickLabel = changeLabel, onClick = onPick)
                .semantics(mergeDescendants = true) {
                    customActions = buildList {
                        if (canPreview) add(CustomAccessibilityAction(previewLabel) { onPreview(); true })
                        if (onMerge != null) add(CustomAccessibilityAction(mergeLabel) { onMerge(); true })
                    }
                }
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
            Text(
                stringResource(R.string.voice_number, voiceId),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            PreviewButton(previewing, canPreview, onPreview, Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable
internal fun PreviewButton(previewing: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: String? = null) {
    IconButton(
        onClick = onClick,
        enabled = enabled && !previewing,
        // Disabled while it speaks, but not faded: the wave is what says so.
        colors = if (previewing) {
            IconButtonDefaults.iconButtonColors(disabledContentColor = MaterialTheme.colorScheme.primary)
        } else {
            IconButtonDefaults.iconButtonColors()
        },
        modifier = modifier,
    ) {
        Icon(
            painterResource(if (previewing) R.drawable.ic_graphic_eq else R.drawable.ic_play),
            contentDescription = label,
            modifier = Modifier.size(24.dp),
        )
    }
}
