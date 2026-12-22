package app.dinle.fonts

import app.dinle.core.model.BookLanguage
import app.dinle.ui.FontAdvances
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** [ReaderFont.systemLettersFor] against the `cmap` of every bundled file. */
class FontCoverageTest {
    // Vietnamese stacks a tone on each of its twelve vowels.
    private val vietnamese = "đăâêôơư" + "aeiouyăâêôơư".flatMap { vowel ->
        "\u0300\u0301\u0303\u0309\u0323".map { tone -> Normalizer.normalize("$vowel$tone", Normalizer.Form.NFC).single() }
    }.joinToString("")

    /** The letters beyond a–z. French ÿ is left out: its capital is in no book's running text, only in a few names. */
    private val letters: Map<BookLanguage, String> = mapOf(
        BookLanguage.EN to "", BookLanguage.TR to "çğıöşüâîû", BookLanguage.ES to "áéíñóúü", BookLanguage.DE to "äöüß",
        BookLanguage.FR to "àâæçéèêëîïôœùûü", BookLanguage.PT to "áâãàçéêíóôõú", BookLanguage.ID to "é",
        BookLanguage.VI to vietnamese, BookLanguage.SV to "åäöé", BookLanguage.DA to "æøåé", BookLanguage.FI to "äöå",
        BookLanguage.IT to "àèéìòù", BookLanguage.NL to "éëïóöü", BookLanguage.PL to "ąćęłńóśźż",
        BookLanguage.CS to "áčďéěíňóřšťúůýž", BookLanguage.HU to "áéíóöőúüű", BookLanguage.HR to "čćđšž",
        BookLanguage.RO to "ăâîșț", BookLanguage.UK to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя",
        BookLanguage.RU to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        BookLanguage.HI to "अआइईउऊऋएऐओऔकखगघङचछजझञटठडढणतथदधनपफबभमयरलवशषसहािीुूृेैोौंःँ़्।",
        BookLanguage.AR to "ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي،؛؟\u064B\u064C\u064D\u064E\u064F\u0650\u0651\u0652",
    )

    private fun lettersOf(language: BookLanguage): String =
        letters.getValue(language).let { it + it.uppercase(Locale.forLanguageTag(language.tag)) }

    /** `alice` + `_regular`, `_bold_italic`…; the weights keep `roboto` apart from `roboto_mono`. */
    private fun files(font: ReaderFont): List<File> {
        val name = Regex(font.id.removePrefix(FontCatalog.BUILTIN_PREFIX) + "(_(regular|semibold|bold|italic|variable))+\\.(ttf|otf)")
        return File("src/main/res/font").listFiles().orEmpty().filter { name.matches(it.name) }
    }

    @Test
    fun theCatalogNamesExactlyTheLanguagesWithMissingLetters() {
        for (font in FontCatalog.builtIns) {
            val cmaps = files(font).map(::FontAdvances)
            assertEquals(font.id, font.id == "builtin:roboto", cmaps.isEmpty()) // the system font: nothing bundled
            val missing = BookLanguage.entries.filter { language ->
                cmaps.any { cmap -> lettersOf(language).any { !cmap.has(it) } }
            }
            assertEquals(font.id, missing.toSet(), font.systemLettersFor)
        }
    }

    /** The reader of a Ukrainian or Russian book sees "uses the phone's font" on exactly these. */
    @Test
    fun theFontsWithoutCyrillicSaySo() {
        for (language in listOf(BookLanguage.UK, BookLanguage.RU)) {
            assertEquals(
                listOf("source_serif_4", "noto_sans", "atkinson_hyperlegible", "roboto_mono", "source_code_pro", "alice"),
                FontCatalog.builtIns.filter { language in it.systemLettersFor }.map { it.id.removePrefix(FontCatalog.BUILTIN_PREFIX) },
            )
        }
    }

    /** v1.8.0: no Devanagari or Arabic is bundled, so such a book says "uses the phone's font" on all but the phone's own. */
    @Test
    fun everyBundledFontLeavesDevanagariAndArabicToThePhone() {
        val (phone, bundled) = FontCatalog.builtIns.partition { it.id == "builtin:roboto" }
        for (language in listOf(BookLanguage.HI, BookLanguage.AR)) {
            assertEquals(13, bundled.count { language in it.systemLettersFor })
        }
        assertEquals(emptySet<BookLanguage>(), phone.single().systemLettersFor)
    }

    /** v1.8.0: Wave B's Cyrillic came with the same font pass. */
    @Test
    fun literataHasModernCyrillic() {
        val cyrillic = "абвгдежзийклмнопрстуфхцчшщъыьэюяёіїєґѝ"
        for (file in files(FontCatalog.default)) {
            val font = FontAdvances(file)
            (cyrillic + cyrillic.uppercase(Locale.ROOT)).forEach { assertTrue("${file.name} $it", font.has(it)) }
        }
    }
}
