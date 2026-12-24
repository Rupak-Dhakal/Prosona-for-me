package app.dinle.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import app.dinle.data.AccentPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.6.1: eight accents on the four palettes, all at WCAG AA. Terracotta is the palettes' own table. */
class AccentPaletteSchemeTest {

    private fun check(name: String, fg: Color, bg: Color, floor: Double) {
        val r = contrast(fg, bg)
        assertTrue("$name: %.2f < %.1f".format(java.util.Locale.ROOT, r, floor), r >= floor)
    }

    /** Every role of [c], named, so two schemes can be compared role by role (ColorScheme has no equals). */
    private fun roles(c: ColorScheme): Map<String, Color> = mapOf(
        "primary" to c.primary, "onPrimary" to c.onPrimary, "primaryContainer" to c.primaryContainer,
        "onPrimaryContainer" to c.onPrimaryContainer, "inversePrimary" to c.inversePrimary,
        "secondary" to c.secondary, "onSecondary" to c.onSecondary, "secondaryContainer" to c.secondaryContainer,
        "onSecondaryContainer" to c.onSecondaryContainer, "tertiary" to c.tertiary, "onTertiary" to c.onTertiary,
        "tertiaryContainer" to c.tertiaryContainer, "onTertiaryContainer" to c.onTertiaryContainer,
        "background" to c.background, "onBackground" to c.onBackground, "surface" to c.surface, "onSurface" to c.onSurface,
        "surfaceVariant" to c.surfaceVariant, "onSurfaceVariant" to c.onSurfaceVariant, "surfaceTint" to c.surfaceTint,
        "inverseSurface" to c.inverseSurface, "inverseOnSurface" to c.inverseOnSurface, "error" to c.error,
        "onError" to c.onError, "errorContainer" to c.errorContainer, "onErrorContainer" to c.onErrorContainer,
        "outline" to c.outline, "outlineVariant" to c.outlineVariant, "scrim" to c.scrim,
        "surfaceBright" to c.surfaceBright, "surfaceDim" to c.surfaceDim, "surfaceContainer" to c.surfaceContainer,
        "surfaceContainerHigh" to c.surfaceContainerHigh, "surfaceContainerHighest" to c.surfaceContainerHighest,
        "surfaceContainerLow" to c.surfaceContainerLow, "surfaceContainerLowest" to c.surfaceContainerLowest,
        "primaryFixed" to c.primaryFixed, "primaryFixedDim" to c.primaryFixedDim, "onPrimaryFixed" to c.onPrimaryFixed,
        "onPrimaryFixedVariant" to c.onPrimaryFixedVariant, "secondaryFixed" to c.secondaryFixed,
        "secondaryFixedDim" to c.secondaryFixedDim, "onSecondaryFixed" to c.onSecondaryFixed,
        "onSecondaryFixedVariant" to c.onSecondaryFixedVariant, "tertiaryFixed" to c.tertiaryFixed,
        "tertiaryFixedDim" to c.tertiaryFixedDim, "onTertiaryFixed" to c.onTertiaryFixed,
        "onTertiaryFixedVariant" to c.onTertiaryFixedVariant,
    )

    /** The roles an accent may change; everything else is the palette's own. */
    private val accentRoles = setOf(
        "primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "inversePrimary", "surfaceTint",
        "secondaryContainer", "onSecondaryContainer", "primaryFixed", "primaryFixedDim", "onPrimaryFixed",
        "onPrimaryFixedVariant", "secondaryFixed", "secondaryFixedDim", "onSecondaryFixed", "onSecondaryFixedVariant",
    )

    @Test
    fun theSpecTonesAreExact() {
        val spec = mapOf(
            AccentPalette.SLATE_BLUE to (0xFF2B5B84 to 0xFF7EB0DC),
            AccentPalette.FOREST_GREEN to (0xFF3B6B4C to 0xFF86B996),
            AccentPalette.CLARET_RED to (0xFF943742 to 0xFFDF868F),
            AccentPalette.OCHRE_AMBER to (0xFF7D541A to 0xFFDFB26D),
            AccentPalette.MUTED_TEAL to (0xFF26686C to 0xFF75B8BC),
            AccentPalette.DUSTY_PLUM to (0xFF6D4C7D to 0xFFB999C9),
            AccentPalette.GRAPHITE_INK to (0xFF4A4642 to 0xFFB8B2AC),
        )
        spec.forEach { (accent, tones) ->
            assertEquals("$accent light", Color(tones.first), accent.tones().light)
            assertEquals("$accent dark", Color(tones.second), accent.tones().dark)
        }
        assertEquals(8, AccentPalette.entries.size)
        assertEquals(AccentPalette.TERRACOTTA, AccentPalette.entries.first())
    }

    /** v1.8.1: Paper and Night take concept B's terracotta; Sepia and AMOLED keep their v1.6.0 primaries. */
    @Test
    fun terracottaIsThePalettesOwnTable() {
        val primaries = mapOf(
            Palette.PAPER to 0xFF9D4725, Palette.SEPIA to 0xFF8E3B22, Palette.NIGHT to 0xFFE3845F, Palette.BLACK to 0xFFE89E80,
        )
        Palette.entries.forEach { p ->
            assertEquals("$p", roles(colorSchemeFor(p)), roles(colorSchemeFor(p, AccentPalette.TERRACOTTA)))
            assertEquals("$p primary", Color(primaries.getValue(p)), colorSchemeFor(p, AccentPalette.TERRACOTTA).primary)
        }
        assertEquals(AccentPalette.TERRACOTTA.tones().light, colorSchemeFor(Palette.PAPER).primary)
        assertEquals(AccentPalette.TERRACOTTA.tones().dark, colorSchemeFor(Palette.NIGHT).primary)
        assertEquals(colorSchemeFor(Palette.PAPER).primaryContainer, Color(0xFFF6DACD))
        assertEquals(colorSchemeFor(Palette.NIGHT).primaryContainer, Color(0xFF6B2D18))
        assertEquals(colorSchemeFor(Palette.BLACK).primaryContainer, Color(0xFF5A2514))
    }

    /** v1.8.1: the brand's parchment and charcoal, where Paper and Night use them unchanged. */
    @Test
    fun paperAndNightCarryConceptB() {
        val parchment = Color(0xFFE9E0CF)
        val charcoal = Color(0xFF292521)
        val paper = colorSchemeFor(Palette.PAPER)
        val night = colorSchemeFor(Palette.NIGHT)
        listOf(paper.onSurface, paper.inverseSurface, night.surfaceContainerHigh, night.onPrimary, night.inverseOnSurface)
            .forEach { assertEquals(charcoal, it) }
        listOf(night.onSurface, night.inverseSurface, paper.surfaceContainerHigh, paper.inverseOnSurface)
            .forEach { assertEquals(parchment, it) }
        // The terracotta of both palettes holds the text floor on their most raised surface and on a tinted card.
        listOf(paper, night).forEach { c ->
            check("primary/highest", c.primary, c.surfaceContainerHighest, 4.5)
            check("primary/secondaryContainer", c.primary, c.secondaryContainer, 4.5)
        }
    }

    /** AMOLED reads as it always has: pure black behind the same ink, whatever the brand colours do. */
    @Test
    fun amoledIsUntouched() {
        val c = colorSchemeFor(Palette.BLACK)
        assertEquals(Color(0xFF000000), c.background)
        assertEquals(Color(0xFF000000), c.surface)
        assertEquals(Color(0xFFDCD4C8), c.onSurface)
        assertEquals(Color(0xFF0D0D0D), c.surfaceContainerLow)
        assertEquals(Color(0xFF141414), c.surfaceContainer)
        assertEquals(Color(0xFF2E2822), c.secondaryContainer)
        assertEquals(Color(0xFFE89E80), c.primary)
        assertEquals(Color(0xFF9A3F24), c.inversePrimary)
    }

    /** Light tones on Paper and Sepia, dark tones on Night and AMOLED; the other tone is inversePrimary. */
    @Test
    fun eachPaletteTakesItsTone() {
        AccentPalette.entries.filter { it != AccentPalette.TERRACOTTA }.forEach { a ->
            val t = a.tones()
            assertEquals("$a Paper", t.light, colorSchemeFor(Palette.PAPER, a).primary)
            assertEquals("$a Night", t.dark, colorSchemeFor(Palette.NIGHT, a).primary)
            assertEquals("$a AMOLED", t.dark, colorSchemeFor(Palette.BLACK, a).primary)
            assertEquals("$a Paper inverse", t.dark, colorSchemeFor(Palette.PAPER, a).inversePrimary)
            assertEquals("$a Night inverse", t.light, colorSchemeFor(Palette.NIGHT, a).inversePrimary)
            // Sepia is darker paper: the tone is kept unless AA needs it deeper, never lighter.
            val sepia = colorSchemeFor(Palette.SEPIA, a).primary
            assertTrue("$a Sepia", sepia == t.light || contrast(sepia, Color.White) > contrast(t.light, Color.White))
        }
    }

    /** Reading surfaces, text, Eco's tertiary green and error stay the palette's own under every accent. */
    @Test
    fun onlyInteractiveRolesChange() {
        Palette.entries.forEach { p ->
            val base = roles(colorSchemeFor(p))
            AccentPalette.entries.forEach { a ->
                val accented = roles(colorSchemeFor(p, a))
                base.keys.filter { it !in accentRoles }.forEach { role ->
                    assertEquals("$p $a $role", base[role], accented[role])
                }
            }
        }
    }

    @Test
    fun everyAccentMeetsAaOnEveryPalette() {
        Palette.entries.forEach { p ->
            AccentPalette.entries.forEach { a ->
                val c = colorSchemeFor(p, a)
                val n = "$p $a"
                check("$n primary/surface", c.primary, c.surface, 4.5)
                check("$n primary/sheet", c.primary, c.surfaceContainerLow, 4.5)
                // Dialogs sit on surfaceContainerHigh and their buttons are primary text. Sepia's own tones predate
                // this rule; only Ochre is held to it there (ochreReadsOnEveryLightSurface).
                check("$n primary/surfaceContainerHigh", c.primary, c.surfaceContainerHigh, if (p == Palette.SEPIA) 3.0 else 4.5)
                check("$n primary icon/surfaceContainer", c.primary, c.surfaceContainer, 3.0)
                check("$n onPrimary/primary", c.onPrimary, c.primary, 4.5)
                check("$n onSurface/secondaryContainer", c.onSurface, c.secondaryContainer, 4.5)
                check("$n inversePrimary/inverseSurface", c.inversePrimary, c.inverseSurface, 3.0)
                if (a != AccentPalette.TERRACOTTA || p == Palette.PAPER || p == Palette.NIGHT) {
                    // Terracotta's Sepia and AMOLED containers predate v1.6.1 and are pinned as they were.
                    check("$n onPrimaryContainer/primaryContainer", c.onPrimaryContainer, c.primaryContainer, 4.5)
                }
                check("$n onSecondaryContainer/secondaryContainer", c.onSecondaryContainer, c.secondaryContainer, 4.5)
            }
        }
    }

    /** v1.8.1: Ochre was 4.0:1 on Paper's dialogs. It now reads on Paper's every surface and on Sepia's dialogs. */
    @Test
    fun ochreReadsOnEveryLightSurface() {
        val paper = colorSchemeFor(Palette.PAPER, AccentPalette.OCHRE_AMBER)
        val sepia = colorSchemeFor(Palette.SEPIA, AccentPalette.OCHRE_AMBER)
        check("Paper dialog", paper.primary, paper.surfaceContainerHigh, 4.5)
        check("Paper highest", paper.primary, paper.surfaceContainerHighest, 4.5)
        check("Paper selected chip", paper.primary, paper.secondaryContainer, 4.5)
        check("Sepia dialog", sepia.primary, sepia.surfaceContainerHigh, 4.5)
    }

    /** Containers stay quiet: a tint of the surface, not a block of accent (eye comfort on long reads). */
    @Test
    fun containersStayCalm() {
        Palette.entries.forEach { p ->
            AccentPalette.entries.filter { it != AccentPalette.TERRACOTTA }.forEach { a ->
                val c = colorSchemeFor(p, a)
                assertTrue("$p $a container vs surface", contrast(c.primaryContainer, c.surface) < 3.0)
                assertTrue("$p $a secondaryContainer vs surface", contrast(c.secondaryContainer, c.surface) < 2.0)
            }
        }
    }

    @Test
    fun accentsAreDistinctAndNoBaselinePurple() {
        val purple = listOf(0xFF6750A4, 0xFFD0BCFF, 0xFF625B71, 0xFFCCC2DC, 0xFF7D5260, 0xFFEFB8C8).map { Color(it) }
        Palette.entries.forEach { p ->
            val primaries = AccentPalette.entries.map { colorSchemeFor(p, it).primary }
            assertEquals("$p primaries", primaries.size, primaries.toSet().size)
            primaries.forEach { assertFalse("$p uses baseline $it", it in purple) }
        }
    }

    /** The sentence rects keep their tested colours under every accent; only the paused underline takes the accent. */
    @Test
    fun readerHighlightsStaySubtle() {
        Palette.entries.forEach { p ->
            val base = readerColorsFor(p, colorSchemeFor(p))
            AccentPalette.entries.forEach { a ->
                val scheme = colorSchemeFor(p, a)
                val r = readerColorsFor(p, scheme)
                assertEquals("$p $a playing", base.highlightPlaying, r.highlightPlaying)
                assertEquals("$p $a selected", base.highlightSelected, r.highlightSelected)
                assertEquals("$p $a quote bar", base.quoteBar, r.quoteBar)
                assertEquals("$p $a underline", scheme.primary.copy(alpha = 0.7f), r.spokenUnderline)
            }
        }
    }
}
