package app.dinle.fonts

import androidx.annotation.FontRes
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import app.dinle.R
import app.dinle.core.model.BookLanguage
import app.dinle.ui.theme.Literata

/** v1.4 spec §4.1: the picker's sections. CUSTOM holds imported fonts; the others hold the bundled 14. */
enum class FontCategory { CUSTOM, SERIF, SANS_SERIF, ACCESSIBILITY, MONOSPACE, DECORATIVE }

/** A font the reader can draw the book with. [displayName] is shown as-is: font names are not translated. */
data class ReaderFont(
    val id: String,
    val displayName: String,
    val category: FontCategory,
    val family: FontFamily,
    /**
     * Book languages with letters this font's files lack: Android draws those from a system font, so the picker says so.
     * `FontCoverageTest` keeps it equal to what the files hold. An imported font is not examined.
     */
    val systemLettersFor: Set<BookLanguage> = emptySet(),
)

/** v1.4 spec §2 and §4.1: the 14 bundled reader fonts, in the spec's order. */
object FontCatalog {
    const val DEFAULT_ID: String = "builtin:literata"
    const val BUILTIN_PREFIX: String = "builtin:"

    private val VIETNAMESE: Set<BookLanguage> = setOf(BookLanguage.VI)
    /** No bundled font has Devanagari: a Hindi book is always drawn in the phone's own (Noto Sans Devanagari on Android). */
    private val DEVANAGARI: Set<BookLanguage> = setOf(BookLanguage.HI)
    /** Nor Arabic (Noto Naskh or Noto Sans Arabic UI on Android). */
    private val ARABIC: Set<BookLanguage> = setOf(BookLanguage.AR)
    private val CYRILLIC: Set<BookLanguage> = setOf(BookLanguage.UK, BookLanguage.RU)

    val builtIns: List<ReaderFont> = listOf(
        // Literata keeps the v1.3 family (Regular/Italic/SemiBold): the UI typography shares it.
        builtIn("literata", "Literata", FontCategory.SERIF, Literata),
        builtIn(
            "merriweather", "Merriweather", FontCategory.SERIF,
            static(R.font.merriweather_regular, R.font.merriweather_italic, R.font.merriweather_bold, R.font.merriweather_bold_italic),
        ),
        builtIn(
            "source_serif_4", "Source Serif 4", FontCategory.SERIF,
            static(R.font.source_serif_4_regular, R.font.source_serif_4_italic, R.font.source_serif_4_bold, R.font.source_serif_4_bold_italic),
            VIETNAMESE + CYRILLIC,
        ),
        builtIn("lora", "Lora", FontCategory.SERIF, variable(R.font.lora_variable, R.font.lora_italic_variable)),
        // The platform sans is Roboto on stock Android: nothing to bundle, and no letters to miss.
        ReaderFont("${BUILTIN_PREFIX}roboto", "Roboto", FontCategory.SANS_SERIF, FontFamily.SansSerif),
        builtIn(
            "source_sans_3", "Source Sans 3", FontCategory.SANS_SERIF,
            variable(R.font.source_sans_3_variable, R.font.source_sans_3_italic_variable),
        ),
        builtIn(
            "pt_sans", "PT Sans", FontCategory.SANS_SERIF,
            static(R.font.pt_sans_regular, R.font.pt_sans_italic, R.font.pt_sans_bold, R.font.pt_sans_bold_italic),
            VIETNAMESE,
        ),
        builtIn(
            "noto_sans", "Noto Sans", FontCategory.SANS_SERIF,
            static(R.font.noto_sans_regular, R.font.noto_sans_italic, R.font.noto_sans_bold, R.font.noto_sans_bold_italic),
            VIETNAMESE + CYRILLIC,
        ),
        builtIn(
            "atkinson_hyperlegible", "Atkinson Hyperlegible", FontCategory.ACCESSIBILITY,
            static(
                R.font.atkinson_hyperlegible_regular,
                R.font.atkinson_hyperlegible_italic,
                R.font.atkinson_hyperlegible_bold,
                R.font.atkinson_hyperlegible_bold_italic,
            ),
            VIETNAMESE + CYRILLIC,
        ),
        builtIn(
            "opendyslexic", "OpenDyslexic", FontCategory.ACCESSIBILITY,
            static(R.font.opendyslexic_regular, R.font.opendyslexic_italic, R.font.opendyslexic_bold, R.font.opendyslexic_bold_italic),
        ),
        builtIn(
            "roboto_mono", "Roboto Mono", FontCategory.MONOSPACE,
            static(R.font.roboto_mono_regular, R.font.roboto_mono_italic, R.font.roboto_mono_bold, R.font.roboto_mono_bold_italic),
            VIETNAMESE + CYRILLIC,
        ),
        builtIn(
            "source_code_pro", "Source Code Pro", FontCategory.MONOSPACE,
            variable(R.font.source_code_pro_variable, R.font.source_code_pro_italic_variable),
            CYRILLIC,
        ),
        // Regular only: bold and italic are synthesized by the platform (spec §2).
        builtIn(
            "alice", "Alice", FontCategory.DECORATIVE, FontFamily(Font(R.font.alice_regular, FontWeight.Normal, FontStyle.Normal)),
            setOf(
                BookLanguage.TR, BookLanguage.VI, BookLanguage.PL, BookLanguage.CS, BookLanguage.HU, BookLanguage.HR, BookLanguage.RO,
            ) + CYRILLIC,
        ),
        // No italic file: italic is synthesized from the upright one.
        builtIn("comfortaa", "Comfortaa", FontCategory.DECORATIVE, variable(R.font.comfortaa_variable, italic = null)),
    )

    private val byId: Map<String, ReaderFont> = builtIns.associateBy { it.id }

    /** Literata: the v1.3 reader font and the fallback for any id that cannot be resolved. */
    val default: ReaderFont get() = builtIns.first()

    fun builtIn(id: String): ReaderFont? = byId[id]

    private fun builtIn(
        key: String,
        name: String,
        category: FontCategory,
        family: FontFamily,
        systemLettersFor: Set<BookLanguage> = emptySet(),
    ): ReaderFont = ReaderFont("$BUILTIN_PREFIX$key", name, category, family, DEVANAGARI + ARABIC + systemLettersFor)

    private fun static(@FontRes regular: Int, @FontRes italic: Int, @FontRes bold: Int, @FontRes boldItalic: Int): FontFamily =
        FontFamily(
            Font(regular, FontWeight.Normal, FontStyle.Normal),
            Font(italic, FontWeight.Normal, FontStyle.Italic),
            Font(bold, FontWeight.Bold, FontStyle.Normal),
            Font(boldItalic, FontWeight.Bold, FontStyle.Italic),
        )

    /**
     * Unmodified variable files (their Reserved Font Names forbid instancing, spec §2): the named weights are picked at
     * runtime on the `wght` axis instead of shipping one file per weight.
     */
    private fun variable(@FontRes upright: Int, @FontRes italic: Int?): FontFamily = FontFamily(
        listOfNotNull(
            axisFont(upright, FontWeight.Normal, FontStyle.Normal),
            axisFont(upright, FontWeight.Bold, FontStyle.Normal),
            italic?.let { axisFont(it, FontWeight.Normal, FontStyle.Italic) },
            italic?.let { axisFont(it, FontWeight.Bold, FontStyle.Italic) },
        ),
    )

    private fun axisFont(@FontRes res: Int, weight: FontWeight, style: FontStyle): Font =
        Font(res, weight, style, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))
}
