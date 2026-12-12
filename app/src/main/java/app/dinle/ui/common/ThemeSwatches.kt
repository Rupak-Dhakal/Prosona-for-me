package app.dinle.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dinle.R
import app.dinle.data.ReaderTheme
import app.dinle.ui.theme.Literata
import app.dinle.ui.theme.Palette
import app.dinle.ui.theme.colorSchemeFor
import app.dinle.ui.theme.resolve

/** The five reader themes as radio swatches (spec §10.5), in the reader's sheet and in Settings. */
@Composable
fun ThemeSwatches(selected: ReaderTheme, onSelect: (ReaderTheme) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.selectableGroup().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ReaderTheme.entries.forEach { theme ->
            Swatch(theme, theme == selected) { onSelect(theme) }
        }
    }
}

@Composable
private fun Swatch(theme: ReaderTheme, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(64.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            SwatchCircle(theme)
            val ring = if (selected) scheme.primary else scheme.outline
            Box(Modifier.size(48.dp).border(if (selected) 2.dp else 1.dp, ring, CircleShape))
            if (selected) {
                Surface(
                    shape = CircleShape,
                    color = scheme.surface,
                    contentColor = scheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = (-2).dp, y = 2.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }
        Text(
            stringResource(theme.label),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun SwatchCircle(theme: ReaderTheme) {
    if (theme == ReaderTheme.AUTO) {
        // Two halves: Paper on the start side, Night on the end side.
        val paper = colorSchemeFor(Palette.PAPER).surface
        val night = colorSchemeFor(Palette.NIGHT).surface
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Canvas(Modifier.size(48.dp)) {
            val start = if (rtl) night else paper
            val end = if (rtl) paper else night
            drawArc(start, 90f, 180f, useCenter = true, topLeft = Offset.Zero, size = Size(size.width, size.height))
            drawArc(end, 270f, 180f, useCenter = true, topLeft = Offset.Zero, size = Size(size.width, size.height))
        }
    } else {
        // Only AUTO depends on the app palette, and AUTO is drawn above; any palette works for the rest.
        val scheme = colorSchemeFor(theme.resolve(app = Palette.PAPER))
        Surface(shape = CircleShape, color = scheme.surface, modifier = Modifier.size(48.dp)) {
            Box(contentAlignment = Alignment.Center) {
                // "Aa" is a visual type sample, not a word: the one literal the spec allows here.
                Text("Aa", fontFamily = Literata, fontSize = 18.sp, color = scheme.onSurface)
            }
        }
    }
}

@get:StringRes
private val ReaderTheme.label: Int
    get() = when (this) {
        ReaderTheme.AUTO -> R.string.theme_auto
        ReaderTheme.PAPER -> R.string.theme_paper
        ReaderTheme.SEPIA -> R.string.theme_sepia
        ReaderTheme.NIGHT -> R.string.theme_night
        ReaderTheme.BLACK -> R.string.theme_black
    }
