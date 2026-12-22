package app.dinle.ui.common

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp

private const val STEP_SP = 0.5f
private const val MIN_SP = 11f

/**
 * A label that wraps between words only. Some single words are wider than a whole row at 200% ("Uitspraakwoordenboek"),
 * and Android then breaks them anywhere; such a label steps down in size until its longest word is whole. Every other
 * label keeps the size of [style].
 */
@Composable
fun WholeWordText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val fitted = remember(text, style, room, measurer, density) {
            // By steps, not by a ratio: Android 14 enlarges small text more than large text.
            generateSequence(style.fontSize.value) { it - STEP_SP }
                .map { style.copy(fontSize = it.sp, lineHeight = style.lineHeight * (it / style.fontSize.value)) }
                .first { it.fontSize.value <= MIN_SP || measurer.longestWordPx(text, it) <= room }
        }
        Text(text, style = fitted)
    }
}
