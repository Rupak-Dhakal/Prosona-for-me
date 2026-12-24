package app.dinle.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.dinle.data.AccentPalette
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * v1.6.1: an accent's two base tones. [light] is drawn on Paper and Sepia, [dark] on Night and AMOLED; each is also
 * the other scheme's inversePrimary (snackbar actions on the inverse surface).
 */
class AccentTones(val light: Color, val dark: Color)

/** The tones the spec names. TERRACOTTA's are the Paper and Night primaries the palettes in Color.kt already carry. */
fun AccentPalette.tones(): AccentTones = when (this) {
    AccentPalette.TERRACOTTA -> AccentTones(Color(0xFF9D4725), Color(0xFFE3845F))
    AccentPalette.SLATE_BLUE -> AccentTones(Color(0xFF2B5B84), Color(0xFF7EB0DC))
    AccentPalette.FOREST_GREEN -> AccentTones(Color(0xFF3B6B4C), Color(0xFF86B996))
    AccentPalette.CLARET_RED -> AccentTones(Color(0xFF943742), Color(0xFFDF868F))
    AccentPalette.OCHRE_AMBER -> AccentTones(Color(0xFF7D541A), Color(0xFFDFB26D))
    AccentPalette.MUTED_TEAL -> AccentTones(Color(0xFF26686C), Color(0xFF75B8BC))
    AccentPalette.DUSTY_PLUM -> AccentTones(Color(0xFF6D4C7D), Color(0xFFB999C9))
    AccentPalette.GRAPHITE_INK -> AccentTones(Color(0xFF4A4642), Color(0xFFB8B2AC))
}

/** WCAG AA for text: primary is also the colour of text buttons and links, so it holds the text floor, not 3:1. */
private const val TEXT_FLOOR = 4.5

/**
 * v1.6.1: [base] (one palette's Material scheme) with [accent] on the roles interactive UI draws with: primary and its
 * container (buttons, FAB, sliders, switches, rings, the play button, the spoken underline), secondaryContainer (the
 * selected chip, segmented button and tab indicator) and their Fixed twins. Surfaces, text, secondary, tertiary (Eco's
 * green) and error are left alone, so the reading surfaces look exactly as before. TERRACOTTA returns [base] itself:
 * the default is the table of Color.kt bit for bit, Sepia's and AMOLED's own terracotta shades included.
 *
 * The roles come from the base tone's hue in HSL, so every accent gets containers of the same weight. A light tone
 * that falls under 4.5:1 on the palette's sheet colour is deepened in 1 % lightness steps until it passes. None does
 * since v1.8.1 made Ochre darker; the step stays as the guard for a new tone. Tones are never lightened.
 */
fun ColorScheme.withAccent(palette: Palette, accent: AccentPalette): ColorScheme {
    if (accent == AccentPalette.TERRACOTTA) return this
    val tones = accent.tones()
    return if (palette.isLight) lightAccent(this, tones) else darkAccent(this, palette, tones)
}

private fun lightAccent(base: ColorScheme, tones: AccentTones): ColorScheme {
    val primary = deepenUntilReadable(tones.light, base.surfaceContainerLow)
    val container = tone(tones.light, saturationScale = 1.0f, lightness = 0.89f).mix(base.background, 0.2f)
    val onContainer = tone(tones.light, saturationScale = 0.9f, lightness = 0.16f)
    val secondaryContainer = tone(tones.light, saturationScale = 0.3f, lightness = 0.9f).mix(base.background, 0.35f)
    val onSecondaryContainer = tone(tones.light, saturationScale = 0.35f, lightness = 0.14f)
    return base.accented(primary, Color.White, container, onContainer, tones.dark, secondaryContainer, onSecondaryContainer)
}

private fun darkAccent(base: ColorScheme, palette: Palette, tones: AccentTones): ColorScheme {
    // AMOLED's containers sit a step lower than Night's, as its terracotta ones do (#5A2514 under #6B2D18).
    val black = palette == Palette.BLACK
    val container = tone(tones.light, saturationScale = 0.75f, lightness = if (black) 0.19f else 0.24f)
    val secondaryContainer = tone(tones.light, saturationScale = 0.25f, lightness = if (black) 0.15f else 0.2f)
    return base.accented(
        primary = tones.dark,
        onPrimary = tone(tones.dark, saturationScale = 0.9f, lightness = 0.14f),
        container = container,
        onContainer = tone(tones.dark, saturationScale = 0.9f, lightness = 0.9f),
        inversePrimary = tones.light,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = tone(tones.dark, saturationScale = 0.35f, lightness = 0.9f),
    )
}

private fun ColorScheme.accented(
    primary: Color,
    onPrimary: Color,
    container: Color,
    onContainer: Color,
    inversePrimary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
): ColorScheme = copy(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = container,
    onPrimaryContainer = onContainer,
    inversePrimary = inversePrimary,
    surfaceTint = primary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    // Spec §4.2's rule for the Fixed roles, kept: xFixed and xFixedDim = xContainer, onXFixed(Variant) = onXContainer.
    primaryFixed = container,
    primaryFixedDim = container,
    onPrimaryFixed = onContainer,
    onPrimaryFixedVariant = onContainer,
    secondaryFixed = secondaryContainer,
    secondaryFixedDim = secondaryContainer,
    onSecondaryFixed = onSecondaryContainer,
    onSecondaryFixedVariant = onSecondaryContainer,
)

private fun deepenUntilReadable(color: Color, background: Color): Color {
    var (h, s, l) = color.toHsl()
    var c = color
    while (contrast(c, background) < TEXT_FLOOR && l > 0.05f) {
        l -= 0.01f
        c = hsl(h, s, l)
    }
    return c
}

/** [base]'s hue with its saturation times [saturationScale], at [lightness]. */
private fun tone(base: Color, saturationScale: Float, lightness: Float): Color {
    val (h, s, _) = base.toHsl()
    return hsl(h, (s * saturationScale).coerceIn(0f, 1f), lightness)
}

private fun Color.mix(other: Color, t: Float): Color = Color(
    red = red + (other.red - red) * t,
    green = green + (other.green - green) * t,
    blue = blue + (other.blue - blue) * t,
)

internal fun contrast(a: Color, b: Color): Double {
    val la = a.luminance().toDouble()
    val lb = b.luminance().toDouble()
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

private data class Hsl(val h: Float, val s: Float, val l: Float)

private fun Color.toHsl(): Hsl {
    val mx = max(red, max(green, blue))
    val mn = min(red, min(green, blue))
    val l = (mx + mn) / 2f
    val d = mx - mn
    if (d == 0f) return Hsl(0f, 0f, l)
    val s = d / (1f - abs(2f * l - 1f))
    val h = when (mx) {
        red -> ((green - blue) / d).mod(6f)
        green -> (blue - red) / d + 2f
        else -> (red - green) / d + 4f
    } * 60f
    return Hsl(h, s.coerceIn(0f, 1f), l)
}

private fun hsl(h: Float, s: Float, l: Float): Color = Color.hsl(h.mod(360f), s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
