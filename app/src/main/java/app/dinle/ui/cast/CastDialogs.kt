package app.dinle.ui.cast

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.cast.VoiceAgeTone
import app.dinle.core.cast.VoiceCatalog
import app.dinle.core.cast.VoiceGender
import app.dinle.core.model.BookLanguage
import app.dinle.data.cast.CastCharacter
import app.dinle.ui.common.readInLayoutDirection

@Composable
internal fun traitBadge(gender: VoiceGender, age: VoiceAgeTone): String = stringResource(
    R.string.cast_badge,
    stringResource(
        when (gender) {
            VoiceGender.FEMALE -> R.string.cast_gender_female
            VoiceGender.MALE -> R.string.cast_gender_male
            VoiceGender.UNKNOWN -> R.string.cast_gender_unknown
        },
    ),
    stringResource(
        when (age) {
            VoiceAgeTone.YOUNG -> R.string.cast_age_young
            VoiceAgeTone.ADULT -> R.string.cast_age_adult
            VoiceAgeTone.MATURE -> R.string.cast_age_mature
        },
    ),
)

/**
 * The ten Quality speakers, each with its traits and a preview; the ones auto-casting leaves out are marked. For the
 * narrator, [defaultVoice] adds "Follows your default voice" on top (a null pick). A pick applies at once and the
 * dialog stays open, so voices can be compared before Done.
 */
@Composable
internal fun VoicePickerDialog(
    title: String,
    language: BookLanguage,
    selected: Int?,
    defaultVoice: Int?,
    previewing: Int?,
    canPreview: Boolean,
    onPick: (Int?) -> Unit,
    onPreview: (Int) -> Unit,
    onMerge: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(title) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                if (defaultVoice != null) {
                    ChoiceRow(
                        title = stringResource(R.string.cast_narrator_default),
                        detail = stringResource(R.string.voice_number, defaultVoice),
                        selected = selected == null,
                        onSelect = { onPick(null) },
                    )
                }
                VoiceCatalog.profiles(language).forEach { profile ->
                    val label = stringResource(R.string.voice_number, profile.id)
                    val detail = buildList {
                        add(traitBadge(profile.gender, profile.ageTone))
                        if (!profile.autoCastEligible) add(stringResource(R.string.cast_not_auto_cast))
                    }.joinToString(" · ")
                    ChoiceRow(
                        title = label,
                        detail = detail,
                        selected = selected == profile.id,
                        onSelect = { onPick(profile.id) },
                        preview = Preview(
                            label = stringResource(R.string.cast_preview_voice, label),
                            playing = previewing == profile.id,
                            enabled = canPreview,
                            onPreview = { onPreview(profile.id) },
                        ),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_done)) } },
        dismissButton = onMerge?.let { merge -> { TextButton(onClick = merge) { Text(stringResource(R.string.cast_merge)) } } },
    )
}

/** "Merge into…": [from]'s lines and names join the character picked here, in that character's voice. */
@Composable
internal fun MergeDialog(from: CastCharacter, candidates: List<CastCharacter>, onMerge: (CastCharacter) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(stringResource(R.string.cast_merge_title, from.name)) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                Text(
                    stringResource(R.string.cast_merge_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                candidates.forEach { c ->
                    ChoiceRow(
                        title = c.name,
                        detail = listOf(
                            stringResource(R.string.voice_number, c.voiceId ?: 0),
                            pluralStringResource(R.plurals.cast_line_count, c.utteranceCount, c.utteranceCount),
                        ).joinToString(" · "),
                        selected = false,
                        onSelect = { onMerge(c) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
internal fun ResetDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.readInLayoutDirection(),
        title = { Text(stringResource(R.string.cast_reset_title)) },
        text = { Text(stringResource(R.string.cast_reset_body)) },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.cast_reset_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private class Preview(val label: String, val playing: Boolean, val enabled: Boolean, val onPreview: () -> Unit)

/** A radio row ≥ 56 dp; its preview button is a labelled TalkBack action of the row, not a separate stop. */
@Composable
private fun ChoiceRow(title: String, detail: String, selected: Boolean, onSelect: () -> Unit, preview: Preview? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .semantics(mergeDescendants = true) {
                if (preview != null && preview.enabled) {
                    customActions = listOf(CustomAccessibilityAction(preview.label) { preview.onPreview(); true })
                }
            }
            .heightIn(min = 56.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (preview != null) {
            PreviewButton(preview.playing, preview.enabled, preview.onPreview, Modifier.clearAndSetSemantics { })
        }
    }
}
