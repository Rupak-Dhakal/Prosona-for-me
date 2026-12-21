package app.dinle.ui.quotes

import android.content.res.Resources
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.db.BookmarkEntity
import app.dinle.domain.quotes.QuoteExportFormat
import app.dinle.domain.quotes.QuoteExportFormatter
import app.dinle.domain.quotes.QuoteExportGrouping
import app.dinle.domain.quotes.QuoteExportLabels
import app.dinle.ui.common.AdaptiveSegments
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SegmentOption

private val FORMATS = listOf(
    QuoteExportFormat.PLAIN_TEXT to R.string.quotes_export_plain,
    QuoteExportFormat.MARKDOWN to R.string.quotes_export_markdown,
)

/** Exports what the archive currently shows (filters applied), as plain text or Markdown, by share or to a file. */
@Composable
fun QuoteExportSheet(
    count: Int,
    format: QuoteExportFormat,
    onFormat: (QuoteExportFormat) -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    DinleSheet(title = stringResource(R.string.quotes_export_title), onDismiss = onDismiss) {
        Text(
            pluralStringResource(R.plurals.quotes_export_count, count, count),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        AdaptiveSegments(FORMATS.map { (option, label) -> SegmentOption(option, stringResource(label)) }, format, onFormat)
        Spacer(Modifier.size(24.dp))
        Button(onClick = onShare, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(painterResource(R.drawable.ic_share), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.quotes_export_share))
        }
        OutlinedButton(onClick = onSave, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(painterResource(R.drawable.ic_save_file), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.quotes_export_save))
        }
    }
}

/** The export document; read at click time from [resources] so the formatter stays pure and Android-free. */
internal fun buildExportText(
    resources: Resources,
    items: List<BookmarkEntity>,
    format: QuoteExportFormat,
    formatDate: (Long) -> String,
): String {
    val labels = QuoteExportLabels(
        documentTitle = resources.getString(R.string.export_document_title),
        bookmark = resources.getString(R.string.bookmark_kind_bookmark),
        quote = resources.getString(R.string.bookmark_kind_quote),
        note = resources.getString(R.string.bookmark_note),
        removedBook = resources.getString(R.string.export_removed_book),
        chapterNumber = { n -> resources.getString(R.string.chapter_number, n) },
        formatDate = formatDate,
    )
    return QuoteExportFormatter.format(items, format, labels, QuoteExportGrouping.BY_BOOK)
}
