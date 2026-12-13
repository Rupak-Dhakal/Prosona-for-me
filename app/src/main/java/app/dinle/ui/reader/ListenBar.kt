package app.dinle.ui.reader

import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.ui.common.Pill
import app.dinle.ui.theme.LocalPalette
import java.util.Date
import java.util.Locale

private val PROGRESS_HEIGHT = 2.dp
private val STATUS_ROW_HEIGHT = 48.dp
private val CONTROLS_ROW_HEIGHT = 88.dp

/**
 * The dock (spec §10.3): chapter progress, a status row (engine, speed, sleep; or an error with a way out) and the
 * transport. Its height is fixed in every playback and error state, so the reader's viewport never changes (I2).
 * Everything that changes a setting lives in the Listening sheet; the pills only show state and open it (D5).
 * v1.6.1: the one exception is the Eco switch beside the transport, drawn when [ecoToggle] is non-null.
 */
@Composable
fun ListenBar(
    listen: ListenState,
    engine: EngineKind,
    speed: Float,
    chapterProgress: Float?,      // 0..1 of the audible (or last spoken) segment in the displayed chapter; null: no fill
    onPlayPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onOpenListening: () -> Unit,
    onOpenModels: () -> Unit,
    ecoToggle: EcoToggleState? = null,
    onToggleEco: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow) {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawLine(colors.outlineVariant, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(PROGRESS_HEIGHT)
                    .clearAndSetSemantics {}
                    .drawBehind {
                        drawRect(colors.outlineVariant)
                        if (chapterProgress != null) {
                            drawRect(colors.primary, size = Size(size.width * chapterProgress.coerceIn(0f, 1f), size.height))
                        }
                    },
            )
            val errorName = when {
                listen.status == PlaybackStatus.ERROR -> listen.error ?: ""
                else -> listen.error
            }
            Row(
                Modifier.fillMaxWidth().height(STATUS_ROW_HEIGHT).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (errorName != null) {
                    ErrorRow(listen.status == PlaybackStatus.ERROR, playbackErrorOf(errorName), onOpenModels)
                } else {
                    StatusPills(listen, engine, speed, onOpenListening)
                }
            }
            Controls(listen, onPlayPause, onSkip, ecoToggle, onToggleEco)
        }
    }
}

@Composable
private fun RowScope.StatusPills(listen: ListenState, engine: EngineKind, speed: Float, onOpenListening: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val openLabel = stringResource(R.string.listening_title)
    val lowered = engine == EngineKind.QUALITY && listen.degraded
    val engineLabel = stringResource(
        when {
            engine == EngineKind.ECO -> R.string.engine_eco
            lowered -> R.string.engine_quality_lowered
            else -> R.string.engine_quality
        },
    )
    Pill(
        label = engineLabel,
        description = if (lowered) stringResource(R.string.cd_engine_lowered) else stringResource(R.string.cd_engine, engineLabel),
        onClickLabel = openLabel,
        containerColor = if (engine == EngineKind.ECO) colors.tertiaryContainer else colors.secondaryContainer,
        contentColor = if (engine == EngineKind.ECO) colors.onTertiaryContainer else colors.onSecondaryContainer,
        icon = if (engine == EngineKind.ECO) R.drawable.ic_eco else R.drawable.ic_spark,
        onClick = onOpenListening,
        modifier = Modifier.weight(1f, fill = false),
    )
    // Locale.ROOT: a machine-formatted number, never "1,2×" (CLAUDE.md code style).
    val speedLabel = String.format(Locale.ROOT, "%.1f×", speed)
    Pill(
        label = speedLabel,
        description = stringResource(R.string.cd_speed, speedLabel),
        onClickLabel = openLabel,
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        icon = R.drawable.ic_tune,
        onClick = onOpenListening,
    )
    Spacer(Modifier.weight(1f))
    val sleepSet = listen.sleepAtMillis != null || listen.sleepTimer == SleepTimer.EndOfChapter
    val sleepLabel = sleepLabel(listen)
    Pill(
        label = sleepLabel,
        description = if (sleepSet) stringResource(R.string.cd_sleep_on, sleepLabel) else stringResource(R.string.cd_sleep_off),
        onClickLabel = openLabel,
        containerColor = if (sleepSet) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (sleepSet) colors.onPrimaryContainer else colors.onSurface,
        icon = R.drawable.ic_bedtime,
        onClick = onOpenListening,
        modifier = Modifier.weight(1f, fill = false),
    )
}

/** Same height as the pills' row: an error never moves the reader's text. */
@Composable
private fun RowScope.ErrorRow(stopped: Boolean, error: PlaybackError?, onOpenModels: () -> Unit) {
    Icon(
        painterResource(R.drawable.ic_info),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.error,
        modifier = Modifier.size(18.dp),
    )
    val message = stringResource(playbackErrorMessage(error))
    Text(
        if (stopped) message else stringResource(R.string.engine_switch_failed, message),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
    )
    if (error == PlaybackError.NO_MODEL) {
        TextButton(onClick = onOpenModels) { Text(stringResource(R.string.action_get_voices)) }
    }
}

@Composable
private fun Controls(
    listen: ListenState,
    onPlayPause: () -> Unit,
    onSkip: (Int) -> Unit,
    ecoToggle: EcoToggleState?,
    onToggleEco: () -> Unit,
) {
    val view = LocalView.current
    val haptic: () -> Unit = { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
    // Equal weights either side keep the transport centred whether or not the Eco switch is drawn.
    Row(
        Modifier.fillMaxWidth().height(CONTROLS_ROW_HEIGHT).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (ecoToggle != null) EcoSwitch(ecoToggle.on) { haptic(); onToggleEco() }
        }
        Transport(listen, onPlayPause, onSkip, haptic)
        Spacer(Modifier.weight(1f))
    }
}

/**
 * v1.6.1: one tap between Eco (one light voice) and Quality (the book's cast). A switch for TalkBack, so it reads as
 * on or off; Eco's leaf on its green container when on, as the engine pill shows it, and quiet when off.
 */
@Composable
private fun EcoSwitch(on: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.cd_eco_toggle)
    Column(
        Modifier
            .widthIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .toggleable(value = on, role = Role.Switch, onValueChange = { onToggle() })
            .semantics { contentDescription = description }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .background(if (on) colors.tertiaryContainer else colors.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_eco),
                contentDescription = null,
                tint = if (on) colors.onTertiaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            stringResource(R.string.engine_eco),
            style = MaterialTheme.typography.labelSmall,
            color = if (on) colors.onSurface else colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(top = 2.dp).clearAndSetSemantics {},
        )
    }
}

@Composable
private fun Transport(listen: ListenState, onPlayPause: () -> Unit, onSkip: (Int) -> Unit, haptic: () -> Unit) {
    val preparing = listen.status == PlaybackStatus.PREPARING || listen.status == PlaybackStatus.BUFFERING
    val light = LocalPalette.current.isLight
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { haptic(); onSkip(-1) }, enabled = listen.engaged, modifier = Modifier.size(56.dp)) {
            Icon(
                painterResource(R.drawable.ic_skip_previous),
                contentDescription = stringResource(R.string.cd_previous_sentence),
                modifier = Modifier.size(28.dp),
            )
        }
        Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
            if (preparing) {
                // Replaces the old spinner at the side: the ring is around the button the user just pressed.
                CircularProgressIndicator(Modifier.size(72.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.primary)
            }
            val playDescription = stringResource(if (listen.active) R.string.cd_pause else R.string.cd_play)
            val preparingDescription = stringResource(R.string.state_preparing_audio)
            FilledIconButton(
                onClick = { haptic(); onPlayPause() },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                shape = CircleShape,
                modifier = Modifier
                    // §6.3: a shadow only on Play (and the FAB), only in light palettes.
                    .shadow(if (light) 3.dp else 0.dp, CircleShape)
                    .size(64.dp)
                    .semantics {
                        contentDescription = playDescription
                        if (preparing) stateDescription = preparingDescription
                    },
            ) {
                Icon(
                    painterResource(if (listen.active) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                )
            }
        }
        IconButton(onClick = { haptic(); onSkip(+1) }, enabled = listen.engaged, modifier = Modifier.size(56.dp)) {
            Icon(
                painterResource(R.drawable.ic_skip_next),
                contentDescription = stringResource(R.string.cd_next_sentence),
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun sleepLabel(listen: ListenState): String {
    val context = LocalContext.current
    return when {
        listen.sleepAtMillis != null -> stringResource(R.string.dock_sleep_at, DateFormat.getTimeFormat(context).format(Date(listen.sleepAtMillis)))
        listen.sleepTimer == SleepTimer.EndOfChapter -> stringResource(R.string.dock_sleep_chapter_end)
        else -> stringResource(R.string.dock_sleep)
    }
}
