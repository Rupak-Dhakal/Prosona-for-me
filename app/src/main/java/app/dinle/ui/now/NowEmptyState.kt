package app.dinle.ui.now

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.common.COVER_CLOTHS
import app.dinle.ui.theme.CoverShape

/** No books yet: an empty desk and one way forward, importing an EPUB. */
@Composable
fun NowEmptyState(importing: Boolean, onImport: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // Three plain cloths leaning on each other: decoration only.
            Box(Modifier.size(width = 120.dp, height = 84.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                listOf(-6f to -24.dp, 0f to 0.dp, 6f to 24.dp).forEachIndexed { i, (angle, dx) ->
                    Box(
                        Modifier
                            // Absolute: a mirrored offset under an unmirrored tilt would make them fall inwards.
                            .absoluteOffset(x = dx)
                            .size(width = 48.dp, height = 72.dp)
                            .rotate(angle)
                            .background(COVER_CLOTHS[i % COVER_CLOTHS.size], CoverShape),
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.now_empty_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                stringResource(R.string.now_empty_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onImport, enabled = !importing) {
                if (importing) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.size(8.dp))
                Text(stringResource(if (importing) R.string.library_adding else R.string.now_import))
            }
        }
    }
}
