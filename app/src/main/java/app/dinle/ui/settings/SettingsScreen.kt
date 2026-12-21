package app.dinle.ui.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.dinle.AppContainer
import app.dinle.BuildConfig
import app.dinle.R
import app.dinle.core.tts.EngineKind
import app.dinle.data.AppLanguage
import app.dinle.ui.backup.BackupScreen
import app.dinle.ui.cast.VoiceModeSegments
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.SettingsGroup
import app.dinle.ui.common.ThemeSwatches
import app.dinle.ui.common.VoicePackNames
import app.dinle.ui.common.label
import app.dinle.ui.common.rememberFollowingSliderState
import app.dinle.ui.common.screenMargin
import app.dinle.ui.library.languageName
import app.dinle.ui.reader.RhythmSegments
import app.dinle.ui.reader.SPEED_INNER_STEPS
import app.dinle.ui.reader.SPEED_RANGE
import app.dinle.ui.reader.TextSteppers
import app.dinle.ui.reader.rhythmHelp
import app.dinle.ui.reader.speedLabel
import app.dinle.ui.theme.TABULAR_NUMS
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Spec §10.7, regrouped in v1.7.1 into four cards: Appearance & Reading, Listening & Voices, Data & Language, About.
 * Writes go straight to DataStore; playback reads them at the next play or restart. There is no engine choice: the main
 * voice is always preferred, the lighter one is an automatic safety net, and voice packs are named in friendly words
 * here (raw pack ids appear only in Manage voice packs).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onLicenses: () -> Unit,
    onModels: () -> Unit,
    /** v1.2: the pronunciation dictionary. */
    onPronunciation: () -> Unit,
) {
    // v1.3: Navigator is frozen, so Backup and restore is a sub-page Settings hosts itself. BackupScreen owns the back
    // press while it is shown (it drops an unconfirmed preview on the way out).
    var showBackup by rememberSaveable { mutableStateOf(false) }
    if (showBackup) {
        BackupScreen(container, onBack = { showBackup = false })
        return
    }

    val vm: SettingsViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SettingsViewModel(
                    container.settingsRepository,
                    container.modelRepository,
                    container.playbackEngine::voiceChanged,
                    container.appLocaleController,
                    container.playbackEngine::castChanged,
                    container.playbackEngine::setSpeed,
                )
            }
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val s = state.settings
    // Slots are keyed by engine and language, so a rotation keeps the open dialog.
    var picking by rememberSaveable { mutableStateOf<Pair<EngineKind, Int>?>(null) }
    var pickingVoice by rememberSaveable { mutableStateOf<Pair<EngineKind, Int>?>(null) }
    var showBatteryHelp by rememberSaveable { mutableStateOf(false) }
    var pickingLanguage by rememberSaveable { mutableStateOf(false) }
    var pickingAppTheme by rememberSaveable { mutableStateOf(false) }
    val activity = LocalActivity.current
    fun slot(key: Pair<EngineKind, Int>?) = key?.let { (k, l) -> state.slots.firstOrNull { it.kind == k && it.language.ordinal == l } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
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
            SectionTitle(stringResource(R.string.settings_section_appearance))
            SettingsGroup(
                listOf(
                    {
                        val themeValue = stringResource(
                            R.string.settings_app_theme_value,
                            stringResource(appThemeName(s.appTheme)),
                            stringResource(s.accentPalette.label),
                        )
                        LinkRow(stringResource(R.string.settings_app_theme), themeValue) {
                            pickingAppTheme = true
                        }
                    },
                    {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.settings_reader_theme), style = MaterialTheme.typography.bodyLarge)
                            SettingsSupporting(stringResource(R.string.theme_auto_help))
                            ThemeSwatches(s.readerTheme, vm::setReaderTheme, Modifier.padding(top = 12.dp))
                        }
                    },
                    {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            TextSteppers(
                                fontScale = s.fontScale,
                                lineHeight = s.lineHeight,
                                onFontScale = { vm.setFontScale(s.fontScale + it) },
                                onLineHeight = { vm.setLineHeight(s.lineHeight + it) },
                            )
                        }
                    },
                    {
                        SettingsSwitchRow(
                            stringResource(R.string.settings_follow),
                            stringResource(R.string.settings_follow_help),
                            s.followAudio,
                            vm::setFollowAudio,
                        )
                    },
                ),
            )

            SectionTitle(stringResource(R.string.settings_listening))
            // The Listening sheet's order: Narration, Rhythm, Speed. No engine row: the main voice is always preferred
            // and the lighter one is an automatic safety net (v1.7.1), explained once above the voices.
            SettingsGroup(
                listOf(
                    {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.settings_default_voice_mode), style = MaterialTheme.typography.bodyLarge)
                            SettingsSupporting(stringResource(R.string.settings_default_voice_mode_help))
                            VoiceModeSegments(s.defaultVoiceCastMode, vm::setDefaultVoiceCastMode, Modifier.padding(top = 12.dp), subtitles = true)
                        }
                    },
                    {
                        SettingsSwitchRow(
                            stringResource(R.string.settings_skip_cues),
                            stringResource(R.string.settings_skip_cues_help),
                            s.defaultSkipDramaSpeakerCues,
                            vm::setDefaultSkipCues,
                        )
                    },
                    {
                        Column(Modifier.padding(16.dp)) {
                            Text(stringResource(R.string.settings_rhythm), style = MaterialTheme.typography.bodyLarge)
                            SettingsSupporting(stringResource(rhythmHelp(s.prosodyPreset)))
                            RhythmSegments(s.prosodyPreset, vm::setProsodyPreset, Modifier.padding(top = 12.dp))
                        }
                    },
                    { SpeedRow(s.speed, vm::setSpeed) },
                    { PauseScaleRow(s.pauseScale, vm::setPauseScale) },
                    {
                        LinkRow(stringResource(R.string.settings_battery_help), stringResource(R.string.settings_battery_help_sub)) {
                            showBatteryHelp = true
                        }
                    },
                ),
            )
            val packFallback = stringResource(R.string.voice_pack_default)
            val voiceRows: List<@Composable () -> Unit> = state.slots.map { slot ->
                {
                    VoiceSlotRow(
                        slot,
                        packLabel = slot.model?.let { VoicePackNames.labels(slot.candidates, packFallback)[it.id] },
                        onPickModel = { picking = slot.kind to slot.language.ordinal },
                        onPickVoice = { pickingVoice = slot.kind to slot.language.ordinal },
                    )
                }
            }
            SettingsGroup(
                listOf<@Composable () -> Unit>(
                    {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text(
                                stringResource(R.string.settings_voices),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { heading() },
                            )
                            SettingsSupporting(stringResource(R.string.settings_voices_help))
                        }
                    },
                ) + voiceRows + listOf<@Composable () -> Unit>(
                    {
                        LinkRow(stringResource(R.string.settings_manage_voices), stringResource(R.string.settings_manage_voices_help), onModels)
                    },
                    {
                        LinkRow(
                            stringResource(R.string.settings_pronunciation),
                            stringResource(R.string.settings_pronunciation_help),
                            onPronunciation,
                        )
                    },
                ),
                modifier = Modifier.padding(top = 12.dp),
            )

            SectionTitle(stringResource(R.string.settings_general))
            SettingsGroup(
                listOf(
                    {
                        LinkRow(stringResource(R.string.settings_language), stringResource(appLanguageName(state.appLanguage))) {
                            pickingLanguage = true
                        }
                    },
                    {
                        LinkRow(stringResource(R.string.settings_backup_title), stringResource(R.string.settings_backup_summary)) {
                            showBackup = true
                        }
                    },
                ),
            )

            SectionTitle(stringResource(R.string.settings_about))
            SettingsGroup(
                listOf(
                    { LinkRow(stringResource(R.string.settings_licenses), stringResource(R.string.settings_licenses_help), onLicenses) },
                    {
                        Column(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(16.dp)) {
                            Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyLarge)
                            SettingsSupporting(stringResource(R.string.settings_offline))
                        }
                    },
                ),
            )
        }
    }

    slot(picking)?.let { slot ->
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.action_close)) } },
            title = { Text(stringResource(R.string.settings_pick_model, engineName(slot.kind), stringResource(languageName(slot.language)))) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            text = {
                // Friendly names only: raw pack ids stay in Manage voice packs (v1.7.1).
                val labels = VoicePackNames.labels(slot.candidates, stringResource(R.string.voice_pack_default))
                Column(Modifier.selectableGroup()) {
                    slot.candidates.forEach { model ->
                        RadioRow(labels.getValue(model.id), model.id == slot.model?.id) { vm.setModel(slot, model); picking = null }
                    }
                }
            },
        )
    }

    slot(pickingVoice)?.let { slot ->
        AlertDialog(
            onDismissRequest = { pickingVoice = null },
            confirmButton = { TextButton(onClick = { pickingVoice = null }) { Text(stringResource(R.string.action_close)) } },
            title = { Text(stringResource(R.string.settings_pick_speaker, engineName(slot.kind), stringResource(languageName(slot.language)))) },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            text = {
                LazyColumn(Modifier.selectableGroup()) {
                    items((0 until (slot.model?.voiceCount ?: 0)).toList()) { id ->
                        RadioRow(stringResource(R.string.voice_number, id), id == slot.voiceId) { vm.setVoice(slot, id); pickingVoice = null }
                    }
                }
            },
        )
    }

    if (showBatteryHelp) BatteryHelpDialog { showBatteryHelp = false }

    if (pickingAppTheme) {
        AppThemeSheet(
            current = s.appTheme,
            accent = s.accentPalette,
            onPick = vm::setAppTheme,
            onPickAccent = vm::setAccentPalette,
            onDismiss = { pickingAppTheme = false },
        )
    }

    if (pickingLanguage) {
        LanguageSheet(
            current = state.appLanguage,
            onPick = { language ->
                pickingLanguage = false
                // API < 33 only; on 33+ the framework recreates the Activity itself. Playback is not touched.
                if (vm.setAppLanguage(language)) activity?.recreate()
            },
            onDismiss = { pickingLanguage = false },
        )
    }
}

/**
 * A sheet, not a segmented button: "Sistem varsayılanı" must not clip at 200% font scale (N6). Each option is named
 * in its own language except "System default", which is in the current UI language.
 */
@Composable
private fun LanguageSheet(current: AppLanguage, onPick: (AppLanguage) -> Unit, onDismiss: () -> Unit) {
    DinleSheet(title = stringResource(R.string.settings_language), onDismiss = onDismiss) {
        Column(Modifier.padding(top = 8.dp).selectableGroup()) {
            AppLanguage.entries.forEach { language ->
                RadioRow(stringResource(appLanguageName(language)), language == current) { onPick(language) }
            }
        }
    }
}

private fun appLanguageName(language: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> R.string.settings_language_system
    AppLanguage.EN -> R.string.language_en
    AppLanguage.TR -> R.string.language_tr
    AppLanguage.ES -> R.string.language_es
    AppLanguage.DE -> R.string.language_de
}

@Composable
private fun engineName(kind: EngineKind): String =
    stringResource(if (kind == EngineKind.QUALITY) R.string.engine_quality else R.string.engine_eco)

@Composable
internal fun SettingsSupporting(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun VoiceSlotRow(slot: VoiceSlot, packLabel: String?, onPickModel: () -> Unit, onPickVoice: () -> Unit) {
    val model = slot.model
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(enabled = slot.candidates.size > 1, onClick = onPickModel)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.settings_voice_slot, engineName(slot.kind), stringResource(languageName(slot.language))),
                style = MaterialTheme.typography.bodyLarge,
            )
            // [packLabel] is the friendly pack name (VoicePackNames), never the raw id Manage voice packs shows.
            val name = packLabel ?: stringResource(R.string.voice_pack_default)
            SettingsSupporting(
                when {
                    model == null -> stringResource(R.string.settings_no_voice)
                    // Import cannot read the speaker count; the first load records it.
                    model.voiceCount == 0 -> stringResource(R.string.settings_play_once, name)
                    else -> name
                },
            )
        }
        if ((model?.voiceCount ?: 0) > 1) {
            AssistChip(
                onClick = onPickVoice,
                label = { Text(stringResource(R.string.voice_number, slot.voiceId)) },
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    detail: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) SettingsSupporting(detail)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun LinkRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            SettingsSupporting(detail)
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

/**
 * PLAN §3.3 "OEM killers": documented, not worked around. Dinle already runs as a media foreground service, which
 * stock Android leaves alone; some vendors stop it anyway unless the app is exempted by hand.
 */
@Composable
private fun BatteryHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
        title = { Text(stringResource(R.string.settings_battery_dialog_title)) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.settings_battery_intro))
                listOf(
                    R.string.settings_battery_xiaomi,
                    R.string.settings_battery_samsung,
                    R.string.settings_battery_huawei,
                    R.string.settings_battery_oneplus,
                    R.string.settings_battery_other,
                ).forEach { id ->
                    // A hanging indent: wrapped lines align with the text, not the bullet.
                    Row {
                        Text("•", Modifier.width(16.dp))
                        Text(stringResource(id), Modifier.weight(1f))
                    }
                }
                Text(stringResource(R.string.settings_battery_more))
            }
        },
    )
}

/**
 * v1.7.1: the default speed, on the Listening sheet's slider (same range, steps and label). Like [PauseScaleRow] it
 * keeps a local draft and saves once on release, so an engaged book restarts its sentence once, not per drag step.
 */
@Composable
private fun SpeedRow(saved: Float, onCommit: (Float) -> Unit) {
    var draft by remember(saved) { mutableFloatStateOf(saved) }
    val label = speedLabel(draft)
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_speed), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS))
        }
        Slider(
            state = rememberFollowingSliderState(draft, SPEED_INNER_STEPS, SPEED_RANGE),
            onValueChange = { draft = it },
            onValueChangeFinished = {
                val v = (draft * 10).roundToInt() / 10f
                if (abs(v - saved) > 0.001f) onCommit(v)
            },
            // TalkBack reads "1.2×", not a bare percentage.
            modifier = Modifier.semantics { stateDescription = label },
        )
    }
}

/**
 * A3.1 P2-3: a local draft while dragging, saved once on release. Saving every drag step rewrote DataStore and, with a
 * book playing, restarted the sentence (setProsody) on each step, like the Listening sheet's speed slider avoids.
 */
@Composable
private fun PauseScaleRow(saved: Float, onCommit: (Float) -> Unit) {
    var draft by remember(saved) { mutableFloatStateOf(saved) }
    // Locale.ROOT for machine-formatted numbers (Turkish decimal-comma safety).
    val label = String.format(Locale.ROOT, "%.2f×", draft)
    Column(Modifier.padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_pause), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS),
            )
        }
        Slider(
            state = rememberFollowingSliderState(draft, steps = 5, valueRange = 0.5f..2.0f),
            onValueChange = { draft = it },
            onValueChangeFinished = { if (abs(draft - saved) > 0.001f) onCommit(draft) },
            // TalkBack reads "1.25×" as the Listening sheet's speed slider does, not a bare percentage.
            modifier = Modifier.semantics { stateDescription = label },
        )
    }
}
