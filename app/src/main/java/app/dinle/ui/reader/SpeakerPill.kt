package app.dinle.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.tts.EngineKind

/**
 * The parts of the pill's label, in order. Persona: the character (or "Narrator") and its voice. Sona: "Sona", the
 * voice heard (Main voice / Lighter voice, so the safety net shows as what plays, never as a choice) and the speaker
 * of a multi-speaker pack. Voice numbers are the Voice cast screen's ("Voice 3").
 */
@Composable
internal fun speakerLabel(speaker: ActiveSpeaker): String {
    val voiceId = when (speaker) {
        is ActiveSpeaker.Character -> speaker.voiceId
        is ActiveSpeaker.Narrator -> speaker.voiceId
        is ActiveSpeaker.Sona -> speaker.voiceId
    }
    // `let` is inline, so the composable call runs in this composition.
    val voice = voiceId?.let { stringResource(R.string.voice_number, it) }
    val parts = when (speaker) {
        is ActiveSpeaker.Character -> listOf(speaker.name, voice)
        is ActiveSpeaker.Narrator -> listOf(stringResource(R.string.cast_narrator), voice)
        is ActiveSpeaker.Sona -> listOf(
            stringResource(R.string.cast_mode_single),
            stringResource(if (speaker.engine == EngineKind.ECO) R.string.engine_eco else R.string.engine_quality),
            voice,
        )
    }
    return parts.filterNotNull().joinToString(" · ")
}

/**
 * Who is speaking, on the Listen stage; a tap opens the Listening sheet (narration, voice, and from there the cast).
 * One line, ellipsized, with the whole label read by TalkBack. Its height grows with the font scale (min 40 dp)
 * instead of clipping at 200%.
 */
@Composable
internal fun SpeakerPill(speaker: ActiveSpeaker, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = speakerLabel(speaker)
    val description = stringResource(R.string.cd_speaker_pill, label)
    val openLabel = stringResource(R.string.listening_title)
    val persona = speaker !is ActiveSpeaker.Sona
    Surface(
        shape = CircleShape,
        color = if (persona) colors.secondaryContainer else colors.surfaceContainerHigh,
        contentColor = if (persona) colors.onSecondaryContainer else colors.onSurface,
        modifier = modifier
            .clip(CircleShape)
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(openLabel) { onClick(); true }
            },
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(if (persona) R.drawable.ic_spark else R.drawable.ic_graphic_eq),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
