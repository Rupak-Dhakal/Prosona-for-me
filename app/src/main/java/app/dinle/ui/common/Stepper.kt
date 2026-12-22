package app.dinle.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.theme.TABULAR_NUMS

private val STEP_BUTTON_SIZE = 48.dp
private val VALUE_MIN_WIDTH = 56.dp

/**
 * A labelled value with − and + buttons: text size, line spacing, and the voice when a model has many. The label has
 * the line to itself when a word of it would not fit beside the buttons (large text, a long language).
 */
@Composable
fun Stepper(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusDescription: String,
    plusDescription: String,
    modifier: Modifier = Modifier,
    minusEnabled: Boolean = true,
    plusEnabled: Boolean = true,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.bodyLarge
    val valueStyle = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS)
    val controls: @Composable () -> Unit = {
        StepButton(R.drawable.ic_remove, minusDescription, minusEnabled, onMinus)
        Text(value, style = valueStyle, textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = VALUE_MIN_WIDTH))
        StepButton(R.drawable.ic_add, plusDescription, plusEnabled, onPlus)
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val beside = remember(label, value, constraints.maxWidth, measurer, density, labelStyle, valueStyle) {
            val valueWidth = maxOf(measurer.measure(value, valueStyle, maxLines = 1).size.width.toFloat(), with(density) { VALUE_MIN_WIDTH.toPx() })
            val room = constraints.maxWidth - with(density) { STEP_BUTTON_SIZE.toPx() } * 2 - valueWidth
            measurer.longestWordPx(label, labelStyle) <= room
        }
        if (beside) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = labelStyle, modifier = Modifier.weight(1f))
                controls()
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                WholeWordText(label, labelStyle)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { controls() }
            }
        }
    }
}

@Composable
private fun StepButton(@DrawableRes icon: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(STEP_BUTTON_SIZE)) {
        val outline = MaterialTheme.colorScheme.outline.copy(alpha = if (enabled) 1f else 0.38f)
        Box(Modifier.size(40.dp).border(1.dp, outline, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = description, modifier = Modifier.size(24.dp))
        }
    }
}
