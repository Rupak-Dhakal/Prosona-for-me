package app.dinle.ui.reader

import app.dinle.ui.reader.ReaderTextShaping.Companion.TURKISH_FEATURES
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import app.dinle.core.model.BookLanguage
import app.dinle.ui.common.isRtl
import app.dinle.ui.theme.bookTextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** N8: Turkish never ligates `fi`; English keeps the font's ligatures. */
class ReaderTextShapingTest {
    private fun resolve(book: String?, ui: String = "en-US") = ReaderTextShaping.resolve(book, ui)

    @Test fun turkishTagsNormalize() {
        listOf("tr", "tr-TR", "TR", "tr_TR", "tur", " Tr-tr ").forEach { tag ->
            val s = resolve(tag)
            assertEquals(tag, "tr", s.localeTag)
            assertEquals(tag, TURKISH_FEATURES, s.fontFeatureSettings)
        }
    }

    @Test fun englishTagsNormalize() {
        listOf("en", "en-US", "EN", "en_GB", "eng").forEach { tag ->
            val s = resolve(tag, ui = "tr-TR")
            assertEquals(tag, "en", s.localeTag)
            assertNull(tag, s.fontFeatureSettings)
        }
    }

    @Test fun blankBookLanguageFallsBackToTurkishUi() {
        listOf(null, "", "  ", "und", "x").forEach { book ->
            val s = resolve(book, ui = "tr-TR")
            assertEquals("tr", s.localeTag)
            assertEquals(TURKISH_FEATURES, s.fontFeatureSettings)
        }
    }

    @Test fun blankBookLanguageFallsBackToEnglishUi() {
        val s = resolve("", ui = "en-US")
        assertEquals("en", s.localeTag)
        assertNull(s.fontFeatureSettings)
    }

    @Test fun bookLanguageWinsOverUi() {
        assertEquals("en", resolve("en", ui = "tr").localeTag)
        assertEquals("tr", resolve("tr", ui = "en").localeTag)
    }

    @Test fun otherLatinLanguageKeepsItsTagAndLigatures() {
        val s = resolve("de-DE", ui = "tr")
        assertEquals("de", s.localeTag)
        assertNull(s.fontFeatureSettings)
    }

    @Test fun nothingKnownFallsBackToEnglish() {
        assertEquals("en", resolve(null, ui = "").localeTag)
    }

    @Test fun appliedStyleCarriesLocaleAndFeatures() {
        val tr = resolve("tr").applyTo(TextStyle())
        assertEquals("tr", tr.localeList?.first()?.language)
        assertEquals(TURKISH_FEATURES, tr.fontFeatureSettings)
        val en = resolve("en").applyTo(TextStyle())
        assertEquals("en", en.localeList?.first()?.language)
        assertNull(en.fontFeatureSettings)
        // Existing features survive: English keeps them as they are, Turkish adds its overrides.
        val tnum = TextStyle(fontFeatureSettings = "tnum")
        assertEquals("tnum", resolve("en").applyTo(tnum).fontFeatureSettings)
        assertEquals("tnum, $TURKISH_FEATURES", resolve("tr").applyTo(tnum).fontFeatureSettings)
    }

    @Test fun bookTextRunsInTheBooksDirectionWhateverTheUis() {
        // Said outright, so an RTL UI cannot turn an English paragraph around, nor an LTR one an Arabic paragraph.
        val rtl = ReaderTextShaping.resolve("ar", "en-US", rtl = true)
        assertEquals(TextDirection.Rtl, bookTextStyle(1f, 1.5f, rtl).textDirection)
        BookLanguage.entries.forEach {
            val shaping = ReaderTextShaping.resolve(it.tag, "ar", it.isRtl)
            assertEquals("$it", if (it == BookLanguage.AR) TextDirection.Rtl else TextDirection.Ltr, bookTextStyle(1f, 1.5f, shaping).textDirection)
        }
        // Start, resolved by the paragraph: right for an RTL book, left for the others.
        assertEquals(TextAlign.Start, bookTextStyle(1f, 1.5f, rtl).textAlign)
    }

    @Test fun anUnknownBookLanguageLeavesTheDirectionToTheLayout() {
        assertEquals(TextDirection.Unspecified, resolve(null).applyTo(TextStyle()).textDirection)
    }
}
