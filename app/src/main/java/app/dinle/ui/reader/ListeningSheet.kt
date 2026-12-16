package app.dinle.ui.reader

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.SleepTimer
import app.dinle.playback.EffectivePlaybackState
import app.dinle.ui.cast.PersonaAvailability
import app.dinle.ui.cast.VoiceCastUi
import app.dinle.ui.cast.VoiceModeSegments
import app.dinle.ui.cast.equalHeight
import app.dinle.ui.cast.noteRes
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.Stepper
import app.dinle.ui.theme.CardShape
import app.dinle.ui.theme.TABULAR_NUMS
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Chips up to this many speakers; past it (some Piper voices have hundreds) a stepper. */
private const val MAX_VOICE_CHIPS = 12

/** The old SPEED_STEPS 0.8 … 1.5: the slider's 6 inner steps give the same eight speeds. */
private val SPEED_RANGE = 0.8f..1.5f
private const val SPEED_INNER_STEPS = 6

private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60)

/**
 * Spec §10.4 and A4: everything about listening in one place, on two axes. Narration (Sona | Persona) and Rhythm come
 * first, then Speed, then Standard | Power Saver. The engine row always shows the preference ([preferredEngine], from
 * Settings); what really plays ([runtime]: Auto-Eco, a lowered Standard) is a calm notice beneath it, never a changed
 * selection, and nothing here writes it back. The sheet stays open after a choice; engine, voice, rhythm and sleep go
 * through the existing ReaderViewModel paths, speed only when the slider is let go.
 */
@Composable
fun ListeningSheet(
    listen: ListenState,
    preferredEngine: EngineKind,
    runtime: EffectivePlaybackState,
    prosodyPreset: ProsodyPreset,
    speed: Float,
    voice: VoiceChoice?,
    vm: ReaderViewModel,
    pronunciationRuleCount: Int,
    onOpenPronunciation: () -> Unit,
    onDismiss: () -> Unit,
    cast: VoiceCastUi? = null,
    onVoiceMode: (VoiceCastMode) -> Unit = {},
    onOpenVoiceCast: () -> Unit = {},
) {
    DinleSheet(title = stringResource(R.string.listening_title), onDismiss = onDismiss) {
        if (cast?.cast != null) NarrationSection(cast, onVoiceMode, onOpenVoiceCast)
        RhythmSection(prosodyPreset, vm::setProsodyPreset)
        SpeedSection(speed, vm::setSpeed)
        EngineSection(preferredEngine, runtimeNotice(preferredEngine, runtime), vm::useEngine)
        if (voice != null && voice.count > 1) VoiceSection(voice, vm::setVoice)
        SleepSection(listen, vm::setSleepTimer)
        PronunciationSection(pronunciationRuleCount, onOpenPronunciation)
    }
}

/** A4 Narration: Sona | Persona for this book, its three Persona states, and the way into its voice cast. */
@Composable
private fun NarrationSection(cast: VoiceCastUi, onMode: (VoiceCastMode) -> Unit, onOpen: () -> Unit) {
    SectionTitle(stringResource(R.string.listening_voice_mode))
    val availability = cast.personaAvailability
    VoiceModeSegments(
        cast.narrationSelection,
        onMode,
        personaEnabled = availability != PersonaAvailability.NO_DISTINCT_CAST,
        subtitles = true,
    )
    // State 1: Persona was picked before the analyzer read the book; it is reading it now.
    if (cast.analyzing && cast.narrationSelection == VoiceCastMode.MULTI_VOICE) {
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Note(stringResource(R.string.narration_analyzing), Modifier.padding(start = 8.dp))
        }
    }
    // State 3 disables Persona; States 1 and 2 keep it, with a note while Power Saver reads it in one voice.
    val note = if (availability == PersonaAvailability.NO_DISTINCT_CAST) R.string.narration_no_cast else cast.personaFallback?.noteRes()
    note?.let { Note(stringResource(it), Modifier.padding(top = 8.dp)) }
    val count = cast.characters.size
    LinkCard(
        icon = R.drawable.ic_graphic_eq,
        title = stringResource(R.string.listening_voice_cast),
        detail = when {
            cast.analyzing -> stringResource(R.string.cast_analyzing)
            count == 0 -> stringResource(R.string.cast_none_found)
            else -> pluralStringResource(R.plurals.cast_character_count, count, count)
        },
        onClick = onOpen,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun RhythmSection(selected: ProsodyPreset, onPick: (ProsodyPreset) -> Unit) {
    SectionTitle(stringResource(R.string.listening_rhythm))
    RhythmSegments(selected, onPick)
    Note(stringResource(rhythmHelp(selected)), Modifier.padding(top = 8.dp))
}

/** The preferred engine, and a calm notice when playback runs another for now (see [runtimeNotice]). */
@Composable
private fun EngineSection(preferred: EngineKind, notice: RuntimeNotice?, onPick: (EngineKind) -> Unit) {
    SectionTitle(stringResource(R.string.listening_engine))
    EngineSegments(preferred, onPick)
    Note(
        stringResource(if (preferred == EngineKind.QUALITY) R.string.listening_quality_help else R.string.listening_eco_help),
        Modifier.padding(top = 8.dp),
    )
    if (notice != null) {
        // The engine heard is the other one: Standard lowered counts as Standard, so name it only for OTHER_ENGINE.
        val other = stringResource(if (preferred == EngineKind.QUALITY) R.string.engine_eco else R.string.engine_quality)
        RuntimeNoticeCard(
            text = when (notice) {
                RuntimeNotice.AUTO_HOT -> stringResource(R.string.listening_notice_auto_hot)
                RuntimeNotice.AUTO_RUNWAY -> stringResource(R.string.listening_notice_auto_runway)
                RuntimeNotice.LOWERED -> stringResource(R.string.listening_lowered_help)
                RuntimeNotice.LOWERED_HOT -> stringResource(R.string.listening_notice_lowered_hot)
                RuntimeNotice.LOWERED_BATTERY -> stringResource(R.string.listening_notice_lowered_battery)
                RuntimeNotice.OTHER_ENGINE -> stringResource(R.string.listening_notice_other, other)
            },
            // Auto-Eco ends here as from its snackbar: Standard reaches the engine (forwardsEngineChoice).
            onUseStandard = if (notice.offersStandard) ({ onPick(EngineKind.QUALITY) }) else null,
        )
    }
}

/** A quiet card, not an alert: the preference stands, and this only says what is heard for now. */
@Composable
private fun RuntimeNoticeCard(text: String, onUseStandard: (() -> Unit)?) {
    Surface(
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = if (onUseStandard != null) 4.dp else 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                )
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 12.dp, end = 8.dp),
                )
            }
            if (onUseStandard != null) {
                TextButton(onClick = onUseStandard, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.autoeco_use_quality))
                }
            }
        }
    }
}

/** Standard | Power Saver, each with its own icon in place of the check mark. Shared with Settings. */
@Composable
fun EngineSegments(selected: EngineKind, onPick: (EngineKind) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(
        Triple(EngineKind.QUALITY, R.drawable.ic_spark, R.string.engine_quality),
        Triple(EngineKind.ECO, R.drawable.ic_eco, R.string.engine_eco),
    )
    SingleChoiceSegmentedButtonRow(modifier.equalHeight()) {
        options.forEachIndexed { i, (kind, icon, label) ->
            SegmentedButton(
                selected = selected == kind,
                onClick = { onPick(kind) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                modifier = Modifier.fillMaxHeight(),
                // At 200% font scale "Güç Tasarrufu" wraps to two centred lines instead of crowding the icon.
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                icon = { Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text(stringResource(label), textAlign = TextAlign.Center, maxLines = 2, softWrap = true) },
            )
        }
    }
}

/** The sheet's one style of help line. */
@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

@Composable
private fun VoiceSection(voice: VoiceChoice, onPick: (Int) -> Unit) {
    SectionTitle(stringResource(R.string.listening_voice))
    if (voice.count <= MAX_VOICE_CHIPS) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(voice.count) { id ->
                FilterChip(
                    selected = id == voice.current,
                    onClick = { onPick(id) },
                    label = { Text(stringResource(R.string.voice_number, id)) },
                )
            }
        }
    } else {
        Stepper(
            label = stringResource(R.string.voice_number, voice.current),
            value = "",
            onMinus = { onPick((voice.current - 1).coerceIn(0, voice.count - 1)) },
            onPlus = { onPick((voice.current + 1).coerceIn(0, voice.count - 1)) },
            minusDescription = stringResource(R.string.cd_previous_voice),
            plusDescription = stringResource(R.string.cd_next_voice),
            minusEnabled = voice.current > 0,
            plusEnabled = voice.current < voice.count - 1,
        )
    }
}

/** A tonal card row that opens something: icon, title and detail (both wrap), chevron. */
@Composable
private fun LinkCard(icon: Int, title: String, detail: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick = onClick, shape = CardShape, color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun SpeedSection(speed: Float, onCommit: (Float) -> Unit) {
    // A local draft while dragging: only the release commits, so the sentence restarts once (I3).
    var draft by remember(speed) { mutableFloatStateOf(speed) }
    val label = speedLabel(draft)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(stringResource(R.string.listening_speed), Modifier.weight(1f))
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS), modifier = Modifier.padding(top = 16.dp))
    }
    Slider(
        value = draft,
        onValueChange = { draft = it },
        valueRange = SPEED_RANGE,
        steps = SPEED_INNER_STEPS,
        onValueChangeFinished = {
            val v = (draft * 10).roundToInt() / 10f
            if (abs(v - speed) > 0.001f) onCommit(v)
        },
        modifier = Modifier.semantics { stateDescription = label },
    )
    Row(Modifier.fillMaxWidth()) {
        val small = MaterialTheme.typography.labelSmall
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(speedLabel(SPEED_RANGE.start), style = small, color = muted, modifier = Modifier.weight(1f))
        Text(speedLabel(SPEED_RANGE.endInclusive), style = small, color = muted)
    }
}

@Composable
private fun SleepSection(listen: ListenState, onPick: (SleepTimer?) -> Unit) {
    SectionTitle(stringResource(R.string.listening_sleep))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SleepChip(stringResource(R.string.sleep_off), null, listen.sleepTimer, onPick)
        SLEEP_MINUTES.forEach { m ->
            SleepChip(pluralStringResource(R.plurals.sleep_minutes, m, m), SleepTimer.Minutes(m), listen.sleepTimer, onPick)
        }
        SleepChip(stringResource(R.string.sleep_end_of_chapter), SleepTimer.EndOfChapter, listen.sleepTimer, onPick)
    }
    listen.sleepAtMillis?.let { at ->
        val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(at))
        Text(
            stringResource(R.string.sleep_stops_at, time),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun PronunciationSection(count: Int, onOpen: () -> Unit) {
    SectionTitle(stringResource(R.string.listening_pronunciation))
    Surface(
        onClick = onOpen,
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_pronunciation),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Text(
                if (count > 0) {
                    pluralStringResource(R.plurals.listening_pronunciation_count, count, count)
                } else {
                    stringResource(R.string.listening_pronunciation_none)
                },
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun SleepChip(label: String, timer: SleepTimer?, current: SleepTimer?, onPick: (SleepTimer?) -> Unit) {
    FilterChip(selected = current == timer, onClick = { onPick(timer) }, label = { Text(label) })
}

// Locale.ROOT: a machine-formatted number, never "1,2×" (CLAUDE.md code style).
private fun speedLabel(speed: Float): String = String.format(Locale.ROOT, "%.1f×", speed)
