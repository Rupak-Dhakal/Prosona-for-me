package app.dinle.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.data.PageFlipMode
import app.dinle.data.Settings
import app.dinle.fonts.CustomFontRepository
import app.dinle.fonts.ReaderFont
import app.dinle.fonts.resolveReaderFont
import app.dinle.ui.common.AdaptiveSegments
import app.dinle.ui.common.DinleSheet
import app.dinle.ui.common.SectionTitle
import app.dinle.ui.common.SegmentOption
import app.dinle.ui.common.Stepper
import app.dinle.ui.common.ThemeSwatches
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Spec §10.5: theme, text size and line spacing, applied live (recomposition and reflow only). v1.4 adds the font
 * picker ([fonts]: bundled plus imported) and page turning; both are settings edits through [vm].
 */
@Composable
fun TextThemeSheet(
    settings: Settings,
    vm: ReaderViewModel,
    fonts: CustomFontRepository,
    bookLanguage: BookLanguage?,
    onDismiss: () -> Unit,
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val customFonts by fonts.fonts.collectAsStateWithLifecycle()
    // The same resolution as the reader, so the row names the face the book is actually drawn in.
    val current = remember(settings.fontId, customFonts) {
        resolveReaderFont(settings.fontId, customFonts, fonts::loadFamily)
    }

    DinleSheet(title = stringResource(R.string.reader_text_and_theme), onDismiss = onDismiss) {
        SectionTitle(stringResource(R.string.theme_title))
        ThemeSwatches(selected = settings.readerTheme, onSelect = vm::setReaderTheme)
        CurrentFontRow(current, onClick = { pickerOpen = true })
        TextSteppers(
            fontScale = settings.fontScale,
            lineHeight = settings.lineHeight,
            onFontScale = vm::setFontScale,
            onLineHeight = vm::setLineHeight,
        )
        PageFlipChoice(settings.pageFlipMode) { mode -> vm.updateSettings { it.copy(pageFlipMode = mode) } }
    }

    if (pickerOpen) {
        FontPickerSheet(
            selectedId = current.id,
            fonts = fonts,
            bookLanguage = bookLanguage,
            onSelect = { id -> vm.updateSettings { it.copy(fontId = id) } },
            onDismiss = { pickerOpen = false },
        )
    }
}

/** "Font" with the current face's name drawn in that face; opens the picker. */
@Composable
private fun CurrentFontRow(font: ReaderFont, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.font_title), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(
            font.displayName,
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = font.family),
            color = colors.primary,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).widthIn(max = 200.dp),
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** v1.4 spec §3.1: scrolling (the v1.3 reader) or swiped pages. */
@Composable
private fun PageFlipChoice(selected: PageFlipMode, onSelect: (PageFlipMode) -> Unit) {
    SectionTitle(stringResource(R.string.reader_page_flip))
    AdaptiveSegments(PageFlipMode.entries.map { SegmentOption(it, stringResource(it.labelRes())) }, selected, onSelect)
}

private fun PageFlipMode.labelRes(): Int = when (this) {
    PageFlipMode.VERTICAL -> R.string.page_flip_vertical
    PageFlipMode.HORIZONTAL -> R.string.page_flip_horizontal
}

/** Text size and line spacing steppers; [onFontScale] and [onLineHeight] take a ±0.1 step. Shared with Settings. */
@Composable
fun TextSteppers(fontScale: Float, lineHeight: Float, onFontScale: (Float) -> Unit, onLineHeight: (Float) -> Unit) {
    Stepper(
        label = stringResource(R.string.text_size),
        value = stringResource(R.string.percent_value, (fontScale * 100).roundToInt()),
        onMinus = { onFontScale(-0.1f) },
        onPlus = { onFontScale(+0.1f) },
        minusDescription = stringResource(R.string.cd_text_smaller),
        plusDescription = stringResource(R.string.cd_text_larger),
        minusEnabled = fontScale > 0.7f + 0.001f,
        plusEnabled = fontScale < 2.0f - 0.001f,
    )
    Stepper(
        label = stringResource(R.string.line_spacing),
        value = String.format(Locale.ROOT, "%.1f", lineHeight),
        onMinus = { onLineHeight(-0.1f) },
        onPlus = { onLineHeight(+0.1f) },
        minusDescription = stringResource(R.string.cd_spacing_less),
        plusDescription = stringResource(R.string.cd_spacing_more),
        minusEnabled = lineHeight > 1.0f + 0.001f,
        plusEnabled = lineHeight < 2.2f - 0.001f,
    )
}
