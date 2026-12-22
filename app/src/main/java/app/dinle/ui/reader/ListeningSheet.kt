package app.dinle.ui.reader

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.SleepTimer
import app.dinle.playback.EffectivePlaybackState
import app.dinle.ui.cast.PersonaAvailability
import app.dinle.ui.cast.VoiceCastUi
import app.dinle.ui.cast.VoiceModeSegments
import app.dinle.ui.cast.noteRes
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.Stepper
import app.dinle.ui.common.forFigures
import app.dinle.ui.common.rememberFollowingSliderState
import app.dinle.ui.theme.CardShape
import app.dinle.ui.theme.TABULAR_NUMS
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Chips up to this many speakers; past it (some Piper voices have hundreds) a stepper. */
private const val MAX_VOICE_CHIPS = 12

/** The old SPEED_STEPS 0.8 … 1.5: the slider's 6 inner steps give the same eight speeds. Shared with Settings. */
internal val SPEED_RANGE: ClosedFloatingPointRange<Float> = 0.8f..1.5f
internal const val SPEED_INNER_STEPS: Int = 6

private val SLEEP_MINUTES = listOf(5, 15, 30, 45, 60)

/**
 * Spec §10.4 and A4: everything about listening in one place. Narration (Sona | Persona), Rhythm, Speed, then voice,
 * sleep and pronunciation. v1.7.1 retired the Standard | Power Saver row: the main voice is always preferred and the
 * lighter one is an automatic safety net, so what really plays ([runtime]) is only a calm notice at the top, with no
 * override, and nothing here writes it back. The sheet stays open after a choice; voice, rhythm and sleep go through
 * the existing ReaderViewModel paths, speed only when the slider is let go.
 */
@Composable
fun ListeningSheet(
    listen: ListenState,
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
        runtimeNotice(runtime)?.let { RuntimeNoticeCard(it) }
        if (cast?.cast != null) NarrationSection(cast, onVoiceMode, onOpenVoiceCast)
        RhythmSection(prosodyPreset, vm::setProsodyPreset)
        SpeedSection(speed, vm::setSpeed)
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
    // State 3 disables Persona; States 1 and 2 keep it, with a note while the lighter voice reads it in one voice.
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

/** A quiet card, not an alert: it only says what is heard for now, and offers no override (the safety net is automatic). */
@Composable
private fun RuntimeNoticeCard(notice: RuntimeNotice) {
    val text = stringResource(
        when (notice) {
            RuntimeNotice.AUTO_HOT -> R.string.listening_notice_auto_hot
            RuntimeNotice.AUTO_RUNWAY -> R.string.listening_notice_auto_runway
            RuntimeNotice.LOWERED -> R.string.listening_lowered_help
            RuntimeNotice.LOWERED_HOT -> R.string.listening_notice_lowered_hot
            RuntimeNotice.OTHER_ENGINE -> R.string.listening_notice_other
        },
    )
    Surface(
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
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
                modifier = Modifier.padding(start = 12.dp),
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
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS).forFigures(), modifier = Modifier.padding(top = 16.dp))
    }
    Slider(
        state = rememberFollowingSliderState(draft, SPEED_INNER_STEPS, SPEED_RANGE),
        onValueChange = { draft = it },
        onValueChangeFinished = {
            val v = (draft * 10).roundToInt() / 10f
            if (abs(v - speed) > 0.001f) onCommit(v)
        },
        modifier = Modifier.semantics { stateDescription = label },
    )
    // SpaceBetween, not a weight: a left-to-right figure in a wide slot would leave its end of a mirrored slider.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val small = MaterialTheme.typography.labelSmall.forFigures()
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Text(speedLabel(SPEED_RANGE.start), style = small, color = muted)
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

// Locale.ROOT: a machine-formatted number, never "1,2×" (CLAUDE.md code style). Shared with Settings.
internal fun speedLabel(speed: Float): String = String.format(Locale.ROOT, "%.1f×", speed)
