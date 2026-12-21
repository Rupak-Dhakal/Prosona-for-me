package app.dinle.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.data.repository.StatsBreakdown
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.durationText
import app.dinle.ui.library.languageName
import app.dinle.ui.theme.TABULAR_NUMS

private val BAR_HEIGHT = 12.dp

/** One slice of a stacked bar; already resolved to text and colour by the caller. */
private data class Share(val label: String, val seconds: Long, val color: Color)

/** The shown month split by mode, then by book language. Empty months get one quiet line instead of two bars. */
@Composable
fun BreakdownBars(breakdown: StatsBreakdown, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.journal_mode_title))
        if (breakdown.totalSeconds <= 0L) {
            Text(
                stringResource(R.string.journal_breakdown_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        } else {
            ShareBar(
                listOf(
                    Share(stringResource(R.string.journal_listening), breakdown.listenSeconds, colors.primary),
                    Share(stringResource(R.string.journal_reading), breakdown.readSeconds, colors.tertiary),
                ),
            )
            SectionTitle(stringResource(R.string.journal_language_title))
            val languages = buildList {
                add(Share(languageName(BookLanguage.TR), breakdown.turkishSeconds, colors.primary))
                add(Share(languageName(BookLanguage.EN), breakdown.englishSeconds, colors.secondary))
                if (breakdown.otherSeconds > 0L) {
                    add(Share(stringResource(R.string.journal_language_other), breakdown.otherSeconds, colors.outline))
                }
            }
            ShareBar(languages)
        }
    }
}

@Composable
private fun ShareBar(shares: List<Share>) {
    val total = shares.sumOf { it.seconds }
    // Decorative: the legend rows below carry the same numbers for TalkBack.
    Row(
        Modifier
            .fillMaxWidth()
            .height(BAR_HEIGHT)
            .clip(RoundedCornerShape(BAR_HEIGHT / 2))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clearAndSetSemantics {},
    ) {
        shares.filter { it.seconds > 0L }.forEach { share ->
            Box(Modifier.weight(share.seconds.toFloat()).fillMaxHeight().background(share.color))
        }
    }
    Column(Modifier.padding(top = 8.dp)) {
        shares.forEach { share -> LegendRow(share, percentOf(share.seconds, total)) }
    }
}

private fun percentOf(part: Long, total: Long): Int =
    if (total <= 0L) 0 else Math.round(part * 100.0 / total).toInt()

@Composable
private fun LegendRow(share: Share, percent: Int) {
    val duration = durationText(share.seconds)
    val percentText = stringResource(R.string.percent_value, percent)
    val description = stringResource(R.string.journal_share_cd, share.label, duration, percentText)
    val numbers = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TABULAR_NUMS)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).background(share.color, CircleShape))
        Text(
            share.label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        Text(duration, style = numbers, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(percentText, style = numbers, modifier = Modifier.padding(start = 12.dp))
    }
}
