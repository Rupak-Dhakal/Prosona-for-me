package app.dinle.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.theme.CardShape

/** Reading works without voices; on Now and in the Library this points the way to listening (the Voices screen). */
@Composable
fun NoVoicesBanner(onGetVoices: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.secondaryContainer, shape = CardShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                IconMedallion(R.drawable.ic_graphic_eq, containerColor = colors.surface, contentColor = colors.primary)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(stringResource(R.string.library_no_voices_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.library_no_voices_body),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Button(onClick = onGetVoices, modifier = Modifier.align(Alignment.End).padding(top = 12.dp)) {
                Text(stringResource(R.string.action_get_voices))
            }
        }
    }
}
