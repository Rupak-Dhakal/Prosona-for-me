package app.dinle.core.search

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0 Wave A: accents of every Latin book language fold one-to-one, so hits keep their exact offsets. */
class LatinFoldTest {
    private fun matches(query: String, text: String): List<String> = runBlocking {
        BookTextSearcher().search(query, 1) { SearchChapter(0, "1", text) }
    }.hits.map { text.substring(it.charOffset, it.charOffset + it.matchLength) }

    @Test
    fun everyLanguageIsFoundWithoutAccents() {
        val words = listOf(
            "francais garcon ou" to "français garçon où", "coracao avos" to "coração avôs", "aret angstrom" to "året Ångström",
            "rodgrod" to "rødgrød", "hyvaa yota" to "hyvää yötä", "perche citta" to "perché città", "een voor" to "één vóór",
            "zolw gesia zrebie lodz" to "żółw gęsia źrebię Łódź", "prilis zlutoucky kun dabelske" to "příliš žluťoučký kůň ďábelské",
            "gyonyoru oz tukor" to "gyönyörű őz tükör", "scucurila sljiva dak" to "šćućurila šljiva đak",
            "tara si padure in paine" to "țară și pădure în pâine", "tara si" to "ţară şi", // the old cedilla letters too
            "duong pho nguoi viet dep qua" to "đường phố người Việt đẹp quá",
        )
        for ((plain, written) in words) {
            assertEquals(written, plain, TurkishFold.fold(written))
            assertEquals(listOf(written), matches(plain, "… $written …"))
            assertEquals(listOf(written.uppercase()), matches(written, "– ${written.uppercase()}!"))
        }
    }

    /** What each char folded to before v1.8.0's Wave A, for the letters of the first four languages. */
    @Test
    fun theFirstFourLanguagesFoldAsBefore() {
        assertEquals("iiiiiissgguuuuuuoooocc", TurkishFold.fold("İIıiÎîŞşĞğÜüÛûÚúÖöÓóÇç"))
        assertEquals("aaaaaaeeiinnß", TurkishFold.fold("ÂâÄäÁáÉéÍíÑñẞ"))
        for (c in ' '..'~') assertEquals(c.lowercaseChar(), TurkishFold.fold(c))
        assertEquals("   ", TurkishFold.fold("\t\n\u00A0"))
        assertEquals("œæ", TurkishFold.fold("ŒÆ"))
        assertEquals("привет", TurkishFold.fold("ПРИВЕТ")) // past the tables: case only
    }

    @Test
    fun aQueryTypedWithCombiningAccentsMatches() {
        assertEquals(listOf("Việt"), matches("Vie\u0323\u0302t", "Tiếng Việt."))
        assertEquals(listOf("été"), matches("e\u0301te\u0301", "Un été long."))
    }
}
