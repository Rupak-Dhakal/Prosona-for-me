package app.dinle.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import app.dinle.data.AppTheme
import app.dinle.data.ReaderTheme

/** Spec §4.1: Paper and Sepia are light; Night and Black are dark. Black is the AMOLED palette (pure #000000). */
enum class Palette(val isLight: Boolean) { PAPER(true), SEPIA(true), NIGHT(false), BLACK(false) }

/** v1.5.2 §2.2: the app chrome's palette. Only SYSTEM looks at the phone's setting; AMOLED is Night on pure black. */
fun AppTheme.resolve(systemDark: Boolean): Palette = when (this) {
    AppTheme.SYSTEM -> if (systemDark) Palette.NIGHT else Palette.PAPER
    AppTheme.PAPER -> Palette.PAPER
    AppTheme.NIGHT -> Palette.NIGHT
    AppTheme.AMOLED -> Palette.BLACK
}

/**
 * Spec §4.6, v1.5.2 §2.4: the reader's palette. AUTO takes the resolved app palette ([app]), not the raw system
 * setting, so an AMOLED app opens AUTO books on Black and the light/dark brightness slot follows along.
 */
fun ReaderTheme.resolve(app: Palette): Palette = when (this) {
    ReaderTheme.AUTO -> app
    ReaderTheme.PAPER -> Palette.PAPER
    ReaderTheme.SEPIA -> Palette.SEPIA
    ReaderTheme.NIGHT -> Palette.NIGHT
    ReaderTheme.BLACK -> Palette.BLACK
}

/** The palette in force, for the few things that differ between light and dark (shadows only in light, §6.3). */
val LocalPalette = staticCompositionLocalOf { Palette.PAPER }

/**
 * v1.5.2: the resolved app palette, kept apart from [LocalPalette] because the reader overrides that one with its own
 * theme. The reader reads this to resolve AUTO and to hand the system bars back to the app's look when it leaves.
 */
val LocalAppPalette = staticCompositionLocalOf { Palette.PAPER }

/** v1.5.2 §2.2: the app's root theme. [appTheme] is resolved here, against the phone's setting only for SYSTEM. */
@Composable
fun DinleTheme(appTheme: AppTheme, content: @Composable () -> Unit) {
    val palette = appTheme.resolve(isSystemInDarkTheme())
    CompositionLocalProvider(LocalAppPalette provides palette) {
        DinleTheme(palette, content)
    }
}

/** "Paper, ink, ember": the fixed palette is the identity, so dynamic colour stays off. */
@Composable
fun DinleTheme(palette: Palette, content: @Composable () -> Unit) {
    val scheme = remember(palette) { colorSchemeFor(palette) }
    val readerColors = remember(palette, scheme) { readerColorsFor(palette, scheme) }
    CompositionLocalProvider(LocalReaderColors provides readerColors, LocalPalette provides palette) {
        MaterialTheme(colorScheme = scheme, typography = DinleTypography, shapes = DinleShapes, content = content)
    }
}
