package app.dinle.ui.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.InstalledModel
import java.util.Locale

/** Debug builds only (PLAN Phase 3): speak a sentence with any installed engine and show load/synth timing and RTF. */
@Composable
fun VoiceTestPanel(state: VoiceTestState, models: List<InstalledModel>, vm: ModelsViewModel) {
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Voice test (debug)", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(state.text, vm::setText, Modifier.fillMaxWidth(), label = { Text("Text") })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BookLanguage.entries.forEach { lang ->
                    FilterChip(state.language == lang, { vm.setLanguage(lang) }, label = { Text(lang.tag.uppercase()) })
                }
            }
            Text("Engine", style = MaterialTheme.typography.labelMedium)
            models.forEach { model ->
                FilterChip(
                    selected = state.modelId == model.id,
                    onClick = { vm.selectModel(model.id) },
                    label = { Text("${model.kind} · ${model.displayName}") },
                )
            }
            if (models.firstOrNull { it.id == state.modelId }?.kind == EngineKind.QUALITY) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The governor's notches: 5 = FULL, 4 = REDUCED, 3 = MINIMAL (ignored by Eco).
                    STEP_CHOICES.forEach { steps ->
                        FilterChip(state.numSteps == steps, { vm.setNumSteps(steps) }, label = { Text("$steps steps") })
                    }
                }
            }
            if (state.voiceCount > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.setVoice((state.voiceId - 1).coerceAtLeast(0)) }) { Text("−") }
                    Text("Voice ${state.voiceId} / ${state.voiceCount - 1}", Modifier.padding(top = 12.dp))
                    OutlinedButton(onClick = { vm.setVoice((state.voiceId + 1).coerceAtMost(state.voiceCount - 1)) }) { Text("+") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !state.busy && state.modelId != null, onClick = vm::speak) {
                    Text(if (state.busy) "Working…" else "Speak")
                }
                OutlinedButton(enabled = !state.busy && state.loadedProfile != null, onClick = vm::releaseEngine) {
                    Text("Release")
                }
            }
            state.speakText?.let { Text("Engine input: $it", style = MaterialTheme.typography.bodySmall) }
            Text(metrics(state), style = MaterialTheme.typography.bodySmall)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

private fun metrics(s: VoiceTestState): String = buildString {
    val p = s.loadedProfile
    appendLine("Loaded: ${p?.let { "${it.kind} ${it.modelId}, ${it.numThreads} thread(s)" } ?: "none"}")
    appendLine("Load: ${s.loadMs?.let { if (it == 0L) "already resident" else "$it ms" } ?: "-"}")
    appendLine("Synth: ${s.synthMs ?: "-"} ms for ${s.audioMs ?: "-"} ms audio (${s.numSteps} steps if Quality)")
    appendLine("RTF: ${fmt(s.rtf)} (mean of last 10: ${fmt(s.meanRtf)})")
    append("Native heap: ${formatMb(s.nativeHeapBytes)}")
}

private val STEP_CHOICES = listOf(5, 4, 3)

private fun fmt(v: Double?): String = v?.let { String.format(Locale.ROOT, "%.3f", it) } ?: "-"
