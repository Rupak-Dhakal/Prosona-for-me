package app.dinle.ui

import java.io.File
import java.nio.ByteBuffer

/**
 * Real glyph widths for the fit budgets, read from a bundled font's `cmap` (format 4) and `hmtx` tables, with no
 * Android or AWT needed. [BOLD] is Noto Sans Bold: a little wider than the Roboto Medium the UI labels are drawn in,
 * so a label that fits by it fits on the phone. The bundled Noto Sans has no Cyrillic, so those letters are measured in
 * Literata SemiBold, whose Cyrillic is as wide as Noto Sans Bold's (within about 3%) and wider than Roboto Medium's.
 *
 * No bundled font has Devanagari (the phone draws it in Noto Sans Devanagari), so Hindi widths are an *estimate*, see
 * [devanagariEm], and so are Arabic ones, see [arabicEm]. What a phone really draws is NEEDS-DEVICE.
 */
internal class FontAdvances(file: File, private val fallback: FontAdvances? = null) {
    private val data: ByteBuffer = ByteBuffer.wrap(file.readBytes())
    private val tables: Map<String, Int> = (0 until u16(4)).associate { i ->
        val at = 12 + 16 * i
        String(ByteArray(4) { data.get(at + it) }, Charsets.US_ASCII) to data.getInt(at + 8)
    }
    private val unitsPerEm: Int = u16(tables.getValue("head") + 18)
    private val hMetrics: Int = u16(tables.getValue("hhea") + 34)
    private val format4: Int = tables.getValue("cmap").let { cmap ->
        (0 until u16(cmap + 2)).map { cmap + data.getInt(cmap + 4 + 8 * it + 4) }.first { u16(it) == 4 }
    }

    private fun u16(at: Int): Int = data.getShort(at).toInt() and 0xFFFF

    private fun glyph(c: Char): Int {
        val segX2 = u16(format4 + 6)
        val ends = format4 + 14
        val starts = ends + segX2 + 2
        for (s in 0 until segX2 step 2) {
            if (c.code > u16(ends + s)) continue
            val start = u16(starts + s)
            if (c.code < start) return 0
            val delta = u16(starts + segX2 + s)
            val rangeAt = starts + 2 * segX2 + s
            val range = u16(rangeAt)
            if (range == 0) return (c.code + delta) and 0xFFFF
            val id = u16(rangeAt + range + 2 * (c.code - start))
            return if (id == 0) 0 else (id + delta) and 0xFFFF
        }
        return 0
    }

    /** Whether the font has a glyph of its own for [c]. */
    fun has(c: Char): Boolean = glyph(c) != 0

    /** The width of [text] in sp at [sizeSp]. A character neither the font nor its fallback has counts as a full em. */
    fun widthSp(text: String, sizeSp: Float): Float =
        text.indices.sumOf { i -> text[i].let { em(it) ?: fallback?.em(it) ?: devanagariEm(it) ?: arabicEm(text, i) ?: 1.0 } }.toFloat() * sizeSp

    private fun em(c: Char): Double? {
        val g = glyph(c)
        return if (g == 0) null else u16(tables.getValue("hmtx") + 4 * minOf(g, hMetrics - 1)).toDouble() / unitsPerEm
    }

    /**
     * The widest a character of its kind gets in Noto Sans Devanagari Bold, rounded up; null outside Devanagari. Marks above
     * and below the headline (matras, anusvara, virama, nukta) add no width. Conjuncts are narrower than their letters, so
     * the sum errs wide: HarfBuzz gave no more for any of the 629 distinct words `values-hi` was first shipped with.
     */
    private fun devanagariEm(c: Char): Double? = when {
        c !in '\u0900'..'\u097F' -> null
        c.category == CharCategory.NON_SPACING_MARK -> 0.0
        c.category == CharCategory.COMBINING_SPACING_MARK -> 0.3
        c in "आओऑऔऋ" -> 1.15
        c in "इईउएऐगघटठडढतदनपबयवषह" -> 0.65
        else -> 0.9
    }

    /**
     * The widest the character at [at] gets in Noto Sans Arabic Bold, which is wider than Noto Naskh Arabic, rounded up;
     * null outside Arabic. A letter that joins the next one is far narrower than at the end of a word, where its tail
     * shows. The sum errs a little wide: HarfBuzz gave no more for any distinct word `values-ar` was first shipped with.
     */
    private fun arabicEm(text: String, at: Int): Double? {
        val c = text[at]
        val next = text.drop(at + 1).firstOrNull { it.category != CharCategory.NON_SPACING_MARK }
        return when {
            c !in '\u0600'..'\u06FF' -> null
            c.category == CharCategory.NON_SPACING_MARK -> 0.0
            c in "اأإآ،؛" -> 0.35
            c in "رزءؤوةدذ؟" -> 0.6
            next != null && next in '\u0621'..'\u064A' && next != 'ء' -> when (c) {
                in "لبتثنيئ" -> 0.42
                in "كفقعغ" -> 0.57
                in "سشصض" -> 1.05
                else -> 0.77
            }
            c in "عغمجحخهلن" -> 0.85
            c in "ئىيقطظك" -> 1.0
            else -> 1.45
        }
    }

    companion object {
        val BOLD: FontAdvances by lazy {
            FontAdvances(File("src/main/res/font/noto_sans_bold.ttf"), FontAdvances(File("src/main/res/font/literata_semibold.ttf")))
        }
    }
}
