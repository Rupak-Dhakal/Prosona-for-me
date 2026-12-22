package app.dinle.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinle.ui.theme.TABULAR_NUMS

internal const val PILL_ICON_DP: Float = 18f
internal const val PILL_ICON_GAP_DP: Float = 6f
internal const val PILL_ICON_SIDE_DP: Float = 10f
internal const val PILL_LABEL_SIDE_DP: Float = 12f

/**
 * A 32dp status pill with a 48dp touch target: the dock's engine, speed and sleep. A null [label] shows the [icon]
 * alone; [description] always says the state in full.
 */
@Composable
fun Pill(
    label: String?,
    description: String,
    onClickLabel: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    /** The label is a number with a sign ("1.2×"), which keeps its order in a right-to-left UI. */
    figures: Boolean = false,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
    ) {
        Row(
            Modifier.height(32.dp).padding(
                start = (if (icon != null) PILL_ICON_SIDE_DP else PILL_LABEL_SIDE_DP).dp,
                end = (if (label != null) PILL_LABEL_SIDE_DP else PILL_ICON_SIDE_DP).dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(PILL_ICON_GAP_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(PILL_ICON_DP.dp))
            if (label != null) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS).let { if (figures) it.forFigures() else it },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
