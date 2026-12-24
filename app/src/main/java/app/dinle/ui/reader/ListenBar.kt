package app.dinle.ui.reader

import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.PlaybackError
import app.dinle.core.tts.PlaybackStatus
import app.dinle.core.tts.SleepTimer
import app.dinle.playback.DowngradeReason
import app.dinle.ui.common.MediaDirection
import app.dinle.ui.common.Pill
import app.dinle.ui.common.pillTextStyle
import app.dinle.ui.common.pillWidth
import app.dinle.ui.common.progressSpan
import app.dinle.ui.common.readInLayoutDirection
import app.dinle.ui.theme.LocalPalette
import java.util.Date
import java.util.Locale

private val PROGRESS_HEIGHT = 2.dp
private val STATUS_ROW_HEIGHT = 48.dp
private val CONTROLS_ROW_HEIGHT = 88.dp

internal const val DOCK_SIDE_PADDING_DP: Float = 12f
internal const val DOCK_PILL_GAP_DP: Float = 8f

// From this font scale on (Android 14 offers up to 2.0) the status area takes two rows; at 1.0 it stays one.
internal const val LARGE_FONT_SCALE: Float = 1.3f

/** The dock's status rows, from the font scale alone and never from content, so its height is stable (I2). */
internal fun dockStatusRows(fontScale: Float): Int = if (fontScale >= LARGE_FONT_SCALE) 2 else 1

/**
 * The dock (spec §10.3): chapter progress, a status row (engine, speed, sleep; or an error with a way out) and the
 * transport. Its height is fixed in every playback and error state, so the reader's viewport never changes (I2); only
 * the font scale, a configuration change, can give the status area a second row.
 * Everything that changes a setting lives in the Listening sheet; the pills only show state and open it (D5).
 * v1.7.1: there is no engine switch anywhere; the voice pill shows what is heard (Main voice / Lighter voice) and marks
 * the automatic safety net from [downgradeReason] (PlaybackEngine.runtimeState), so it never reads as a choice.
 * The progress line and the transport are [MediaDirection]: left to right in every UI, as Material asks of media
 * controls. The status pills are ordinary UI and mirror with it.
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
    downgradeReason: DowngradeReason = DowngradeReason.NONE,
    /** False when the reader's mode bar sits below the dock and takes the navigation-bar inset itself. */
    applyNavigationInsets: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLow) {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind { drawLine(colors.outlineVariant, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
                .then(if (applyNavigationInsets) Modifier.windowInsetsPadding(WindowInsets.navigationBars) else Modifier),
        ) {
            MediaDirection {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(PROGRESS_HEIGHT)
                        .clearAndSetSemantics {}
                        .drawBehind {
                            drawRect(colors.outlineVariant)
                            if (chapterProgress != null) {
                                val span = progressSpan(chapterProgress, size.width, layoutDirection)
                                drawRect(colors.primary, Offset(span.start, 0f), Size(span.endInclusive - span.start, size.height))
                            }
                        },
                )
            }
            val errorName = when {
                listen.status == PlaybackStatus.ERROR -> listen.error ?: ""
                else -> listen.error
            }
            // Two status rows from font scale alone, never from content: the height still cannot change with playback
            // or error state (I2), and a 200% engine label no longer collapses to "+ St…" beside speed and sleep.
            val statusRows = dockStatusRows(LocalDensity.current.fontScale)
            if (errorName != null) {
                ErrorRow(
                    listen.status == PlaybackStatus.ERROR,
                    playbackErrorOf(errorName),
                    onOpenModels,
                    preferredLines = statusRows + 1,
                    modifier = Modifier.fillMaxWidth().height(STATUS_ROW_HEIGHT * statusRows).padding(horizontal = DOCK_SIDE_PADDING_DP.dp),
                )
            } else {
                val pill = enginePill(engine, listen.degraded, downgradeReason)
                StatusPills(listen, pill, speed, onOpenListening, twoRows = statusRows == 2)
            }
            Controls(listen, onPlayPause, onSkip)
        }
    }
}

/**
 * One 48dp row at normal sizes; from [LARGE_FONT_SCALE] the engine pill has its own row above speed and sleep. In one
 * row speed and sleep take their own width and the engine pill gets all that is left; when its name needs more, the
 * speed pill gives up its icon first ("1.2×" says enough), and then the name takes a second line inside its pill.
 */
@Composable
private fun StatusPills(
    listen: ListenState,
    pill: EnginePill,
    speed: Float,
    onOpenListening: () -> Unit,
    twoRows: Boolean,
) {
    val openLabel = stringResource(R.string.listening_title)
    val rowModifier = Modifier.fillMaxWidth().height(STATUS_ROW_HEIGHT).padding(horizontal = DOCK_SIDE_PADDING_DP.dp)
    val arrangement = Arrangement.spacedBy(DOCK_PILL_GAP_DP.dp)
    if (twoRows) {
        Column(Modifier.fillMaxWidth()) {
            Row(rowModifier, horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
                EnginePillFor(pill, openLabel, onOpenListening, Modifier.weight(1f, fill = false))
            }
            Row(rowModifier, horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SpeedAndSleepPills(listen, speed, openLabel, onOpenListening)
            }
        }
    } else {
        val name = stringResource(pill.label())
        val speedLabel = dockSpeedLabel(speed)
        val sleep = sleepLabel(listen)
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val style = pillTextStyle()
        BoxWithConstraints(rowModifier) {
            val (allIcons, wraps) = remember(name, speedLabel, sleep, maxWidth, measurer, density, style) {
                fun width(label: String): Dp = with(density) { measurer.measure(label, style, maxLines = 1).size.width.toDp() }
                fun row(name: Dp, speedIcon: Boolean): Dp {
                    val pills = listOf(pillWidth(name, icon = true), pillWidth(width(speedLabel), speedIcon), pillWidth(sleep?.let(::width), icon = true))
                    // 1 dp for the rounding of three pills and two gaps to whole pixels.
                    return pills.fold(1.dp + DOCK_PILL_GAP_DP.dp * (pills.size - 1)) { sum, pill -> sum + pill }
                }
                // A second line only for whole words: on a very narrow screen an ellipsis reads better than a broken word.
                (row(width(name), speedIcon = true) <= maxWidth) to (row(name.split(' ').maxOf(::width), speedIcon = false) <= maxWidth)
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = arrangement, verticalAlignment = Alignment.CenterVertically) {
                // The box takes the slack, not a spacer beside the pill: a weighted spacer would keep a share for itself.
                Box(Modifier.weight(1f)) { EnginePillFor(pill, openLabel, onOpenListening, Modifier, maxLines = if (wraps) 2 else 1) }
                SpeedAndSleepPills(listen, speed, openLabel, onOpenListening, speedIcon = allIcons)
            }
        }
    }
}

@StringRes
private fun EnginePill.label(): Int = when (this) {
    EnginePill.MAIN -> R.string.engine_quality
    EnginePill.MAIN_LOWERED -> R.string.engine_quality_lowered
    EnginePill.LIGHTER -> R.string.engine_eco
    EnginePill.LIGHTER_AUTO -> R.string.engine_eco_auto
}

// Locale.ROOT: a machine-formatted number, never "1,2×" (CLAUDE.md code style).
private fun dockSpeedLabel(speed: Float): String = String.format(Locale.ROOT, "%.1f×", speed)

@Composable
private fun EnginePillFor(pill: EnginePill, openLabel: String, onOpenListening: () -> Unit, modifier: Modifier, maxLines: Int = 1) {
    val colors = MaterialTheme.colorScheme
    val lighter = pill == EnginePill.LIGHTER || pill == EnginePill.LIGHTER_AUTO
    val engineLabel = stringResource(pill.label())
    Pill(
        label = engineLabel,
        description = when (pill) {
            EnginePill.MAIN_LOWERED -> stringResource(R.string.cd_engine_lowered)
            EnginePill.LIGHTER_AUTO -> stringResource(R.string.cd_engine_auto)
            else -> stringResource(R.string.cd_engine, engineLabel)
        },
        onClickLabel = openLabel,
        containerColor = if (lighter) colors.tertiaryContainer else colors.secondaryContainer,
        contentColor = if (lighter) colors.onTertiaryContainer else colors.onSecondaryContainer,
        icon = if (lighter) R.drawable.ic_eco else R.drawable.ic_spark,
        onClick = onOpenListening,
        modifier = modifier,
        maxLines = maxLines,
    )
}

/** Both at their natural width. Sleep is a bare moon while off; set, it adds when: a clock time or the chapter's end. */
@Composable
internal fun SpeedAndSleepPills(
    listen: ListenState,
    speed: Float,
    openLabel: String,
    onOpenListening: () -> Unit,
    speedIcon: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val speedLabel = dockSpeedLabel(speed)
    Pill(
        label = speedLabel,
        description = stringResource(R.string.cd_speed, speedLabel),
        onClickLabel = openLabel,
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        icon = if (speedIcon) R.drawable.ic_tune else null,
        onClick = onOpenListening,
        figures = true,
    )
    val sleepSet = listen.sleepAtMillis != null || listen.sleepTimer == SleepTimer.EndOfChapter
    Pill(
        label = sleepLabel(listen),
        description = sleepDescription(listen),
        onClickLabel = openLabel,
        containerColor = if (sleepSet) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (sleepSet) colors.onPrimaryContainer else colors.onSurface,
        icon = R.drawable.ic_bedtime,
        onClick = onOpenListening,
    )
}

/**
 * The message whole, whatever the language and the font scale, in a row whose height the caller fixes: an error never
 * moves the reader's text. What is beside the message makes room for it in this order: the icon goes, then "Get voices"
 * becomes a chevron and the whole row the button. A message still longer than [preferredLines] takes every line the row's
 * height has, and only then smaller letters, never smaller than they are at font scale 1.0.
 */
@Composable
internal fun ErrorRow(stopped: Boolean, error: PlaybackError?, onOpenModels: () -> Unit, preferredLines: Int, modifier: Modifier = Modifier) {
    val reason = stringResource(playbackErrorMessage(error))
    val message = if (stopped) reason else stringResource(R.string.engine_switch_failed, reason)
    val getVoices = stringResource(R.string.action_get_voices)
    val style = MaterialTheme.typography.labelMedium
    val buttonStyle = MaterialTheme.typography.labelLarge
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val (form, fitted) = remember(message, getVoices, error, preferredLines, constraints, measurer, density, direction, style, buttonStyle) {
            val padding = ButtonDefaults.TextButtonContentPadding
            val button = with(density) { measurer.measure(getVoices, buttonStyle, maxLines = 1).size.width.toDp() } +
                padding.calculateStartPadding(direction) + padding.calculateEndPadding(direction)
            val forms = if (error == PlaybackError.NO_MODEL) ErrorForm.entries else ErrorForm.entries - ErrorForm.ROW_BUTTON
            fun fits(form: ErrorForm, style: TextStyle, maxLines: Int): Boolean {
                val action = when {
                    error != PlaybackError.NO_MODEL -> 0.dp
                    form == ErrorForm.ROW_BUTTON -> ERROR_CHEVRON + ERROR_GAP
                    else -> maxOf(button, ButtonDefaults.MinWidth) + ERROR_GAP
                }
                val room = maxWidth - action - if (form == ErrorForm.ICON) ERROR_ICON + ERROR_GAP else 0.dp
                return room > 0.dp && measurer.fits(message, style, constraints.copy(minWidth = 0, minHeight = 0, maxWidth = with(density) { room.roundToPx() }), maxLines)
            }
            forms.firstOrNull { fits(it, style, preferredLines) }?.let { it to style }
                ?: style.downToUnscaled(density).firstNotNullOfOrNull { smaller ->
                    forms.firstOrNull { fits(it, smaller, Int.MAX_VALUE) }?.let { it to smaller }
                }
                ?: (forms.last() to style.downToUnscaled(density).last())
        }
        val rowButton = form == ErrorForm.ROW_BUTTON
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (rowButton) {
                        Modifier.fillMaxHeight().heightIn(min = 48.dp).clickable(onClickLabel = getVoices, role = Role.Button, onClick = onOpenModels)
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(ERROR_GAP),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (form == ErrorForm.ICON) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(ERROR_ICON),
                )
            }
            Text(
                message,
                style = fitted,
                color = MaterialTheme.colorScheme.onSurface,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (rowButton) {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ERROR_CHEVRON),
                )
            } else if (error == PlaybackError.NO_MODEL) {
                TextButton(onClick = onOpenModels) { Text(getVoices) }
            }
        }
    }
}

/** What stands beside an error's message, the roomiest for the message last. */
private enum class ErrorForm { ICON, NO_ICON, ROW_BUTTON }

private val ERROR_ICON = 18.dp
private val ERROR_CHEVRON = 24.dp
private val ERROR_GAP = 8.dp

/** This style, then ever smaller, down to the size it has at font scale 1.0 (the last one). */
private fun TextStyle.downToUnscaled(density: Density): Sequence<TextStyle> {
    val least = with(density) { fontSize.value.dp.toSp() }.value / fontSize.value
    return generateSequence(1f) { it - ERROR_SIZE_STEP }.takeWhile { it > least }.plus(least)
        .map { copy(fontSize = fontSize * it, lineHeight = lineHeight * it) }
}

private const val ERROR_SIZE_STEP = 0.05f

private fun TextMeasurer.fits(text: String, style: TextStyle, room: Constraints, maxLines: Int): Boolean {
    val result = measure(text, style, maxLines = maxLines, constraints = room)
    return !result.didOverflowHeight && !result.didOverflowWidth && !result.multiParagraph.didExceedMaxLines
}

/** The dock's and the Listen stage's transport: previous, play, next from left to right in every UI ([MediaDirection]). */
@Composable
internal fun Controls(listen: ListenState, onPlayPause: () -> Unit, onSkip: (Int) -> Unit) {
    val view = LocalView.current
    val haptic: () -> Unit = { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK) }
    MediaDirection {
        Row(
            Modifier.fillMaxWidth().height(CONTROLS_ROW_HEIGHT).padding(horizontal = 8.dp).readInLayoutDirection(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Transport(listen, onPlayPause, onSkip, haptic)
        }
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

/** The dock's words for a set sleep timer; null (the moon alone) while it is off. */
@Composable
private fun sleepLabel(listen: ListenState): String? = when {
    listen.sleepAtMillis != null -> clockTime(listen.sleepAtMillis)
    listen.sleepTimer == SleepTimer.EndOfChapter -> stringResource(R.string.dock_sleep_chapter_end)
    else -> null
}

@Composable
private fun sleepDescription(listen: ListenState): String = when {
    listen.sleepAtMillis != null -> stringResource(R.string.cd_sleep_on, clockTime(listen.sleepAtMillis))
    listen.sleepTimer == SleepTimer.EndOfChapter -> stringResource(R.string.cd_sleep_on, stringResource(R.string.sleep_end_of_chapter))
    else -> stringResource(R.string.cd_sleep_off)
}

@Composable
private fun clockTime(millis: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(Date(millis))
