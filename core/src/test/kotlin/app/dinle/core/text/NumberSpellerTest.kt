package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import app.dinle.core.model.BookLanguage.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

/** v1.8.0: Supertonic garbles digits in every language but English. The word tables were compared with ICU's (0 to 2100 and up). */
class NumberSpellerTest {
    private fun check(language: BookLanguage, vararg cases: Pair<String, String>) =
        cases.forEach { (written, spoken) -> assertEquals("$language: $written", spoken, NumberSpeller.spell(written, language)) }

    @Test
    fun aYearInEveryLanguage() {
        mapOf(
            ES to "mil novecientos veintitrés", DE to "neunzehnhundert dreiundzwanzig", FR to "mille neuf cent vingt-trois",
            PT to "mil novecentos e vinte e três", ID to "seribu sembilan ratus dua puluh tiga",
            VI to "một ngàn chín trăm hai mươi ba", SV to "nittonhundratjugotre", DA to "nittenhundrede og tre og tyve",
            FI to "tuhat yhdeksänsataa kaksikymmentäkolme", IT to "millenovecentoventitré", NL to "negentienhonderddrieëntwintig",
            PL to "tysiąc dziewięćset dwadzieścia trzy", CS to "tisíc devět set dvacet tři", HU to "ezerkilencszázhuszonhárom",
            HR to "tisuću devetsto dvadeset tri", RO to "o mie nouă sute douăzeci și trei",
            UK to "тисяча дев'ятсот двадцять три", RU to "тысяча девятьсот двадцать три", HI to "उन्नीस सौ तेईस",
        ).forEach { (language, words) -> check(language, "1923" to words) }
    }

    @Test
    fun noDigitIsLeftForTheVoiceInAnyLanguageButEnglish() {
        // Turkish is spelled earlier, in speakText itself.
        val text = "a 0, 1, 7; 15 21 80 99 100 101 580 1000 1100 2026 21000 300000 5000000 7000000000 1234567890123 007 3,5 2.75 50% 10:30 1990-1995 MP3"
        for (language in BookLanguage.entries - EN - TR) {
            val spoken = NumberSpeller.spell(text, language)
            assertFalse("$language: $spoken", spoken.any { it.isDigit() || it in "[]<>{}|&=%" })
        }
        assertSame(text, NumberSpeller.spell(text, EN))
        for (language in BookLanguage.entries) "¿Qué? No.".let { assertSame(it, NumberSpeller.spell(it, language)) }
    }

    @Test
    fun whereANumberChangesItsNeighbour() {
        check(ES, "21 000 casas" to "veintiún mil casas", "300 sillas" to "trescientas sillas", "300 días" to "trescientos días", "21 horas" to "veintiuna horas", "1 kilo" to "un kilo", "1 y 2" to "uno y dos", "500" to "quinientos")
        check(DE, "21 Tage" to "einundzwanzig Tage", "1 Haus" to "ein Haus", "1 und 2" to "eins und zwei", "1101" to "elfhundert eins")
        check(FR, "71 et 81" to "soixante-et-onze et quatre-vingt-un", "80" to "quatre-vingts", "200" to "deux cents",
            "280 000" to "deux cent quatre-vingt mille", "99" to "quatre-vingt-dix-neuf")
        check(PT, "300 cadeiras" to "trezentas cadeiras", "22 casas" to "vinte e duas casas", "2 dias" to "dois dias", "2 livros" to "dois livros", "1100" to "mil e cem", "1101" to "mil cento e um", "2005" to "dois mil e cinco")
        check(IT, "108" to "centotto", "180" to "centottanta", "21.000" to "ventunmila", "28" to "ventotto", "33" to "trentatré")
        check(SV, "21 000" to "tjugoettusen", "1000" to "ettusen")
        check(DA, "2345" to "to tusind tre hundrede og fem og fyrre", "1005" to "et tusind og fem")
        check(NL, "22" to "tweeëntwintig", "2000" to "tweeduizend")
        check(PL, "2000" to "dwa tysiące", "5000" to "pięć tysięcy", "22 000" to "dwadzieścia dwa tysiące")
        check(CS, "2000" to "dva tisíce", "5000" to "pět tisíc", "200" to "dvě stě")
        check(HU, "2 ház" to "két ház", "2 és 3" to "kettő és három", "12 000" to "tizenkétezer")
        check(HR, "2000" to "dvije tisuće", "21.000" to "dvadeset jedna tisuća")
        check(RO, "2000" to "două mii", "20.000" to "douăzeci de mii", "12.000" to "douăsprezece mii")
        check(RU, "2000" to "две тысячи", "21 000" to "двадцать одна тысяча", "5000" to "пять тысяч")
        check(UK, "2000" to "дві тисячі", "12 000" to "дванадцять тисяч")
        check(VI, "15" to "mười lăm", "21" to "hai mươi mốt", "105" to "một trăm lẻ năm", "2005" to "hai ngàn không trăm lẻ năm")
        check(VI, "năm 1923" to "năm một chín hai ba", "năm 1900" to "năm một ngàn chín trăm", "1923 người" to "một ngàn chín trăm hai mươi ba người")
        check(HI, "1,00,000" to "एक लाख", "४५ कमरे" to "पैंतालीस कमरे", "2,50,00,000" to "दो करोड़ पचास लाख")
    }

    @Test
    fun marksAroundANumber() {
        check(ES, "1.250.300 euros, 3,5 %" to "un millón doscientos cincuenta mil trescientos euros, tres coma cinco por ciento")
        check(FR, "à 10:05" to "à dix zéro cinq", "1990-1995" to "mille neuf cent quatre-vingt-dix, mille neuf cent quatre-vingt-quinze")
        check(IT, "Aprì nel 1923." to "Aprì nel millenovecentoventitré.", "12/05/1990" to "dodici zero cinque millenovecentonovanta")
        check(NL, "1,2,3" to "een,twee,drie", "5km" to "vijf km", "A4" to "A vier")
        check(HR, "1923. godine" to "tisuću devetsto dvadeset tri godine")
        check(HU, "1923-ban" to "ezerkilencszázhuszonháromban", "2-3" to "kettő, három")
        check(ID, "ke-3" to "ke-tiga")
        check(RO, "al 3-lea" to "al treilea", "a 2-a" to "a doua", "al 8-lea" to "al optulea")
    }

    @Test
    fun ordinalsDatesAndYears() {
        check(DE, "Der 3. Oktober" to "Der dritte Oktober", "am 21. Mai" to "am einundzwanzigsten Mai", "im 19. Jahrhundert" to "im neunzehnten Jahrhundert")
        check(DA, "den 3. maj" to "den tredje maj", "den 21. maj" to "den en og tyvende maj", "Der var 3. Han gik" to "Der var tre. Han gik")
        check(FI, "3. toukokuuta" to "kolmas toukokuuta", "22. päivä" to "kahdeskymmenestoinen päivä")
        check(CS, "3. října" to "třetího října", "21. ledna" to "dvacátého prvního ledna", "3. kapitola" to "třetí kapitola")
        check(HR, "3. svibnja" to "trećeg svibnja", "21. rujna" to "dvadeset prvog rujna", "3. put" to "treći put")
        check(HU, "május 3. napján" to "május harmadik napján", "május 1-jén" to "május elsején", "május 22-én" to "május huszonkettedikén")
        check(PL, "3. dnia" to "trzeciego dnia", "21 maja" to "dwudziestego pierwszego maja", "3 majątki" to "trzy majątki",
            "w 1923 roku" to "w tysiąc dziewięćset dwudziestym trzecim roku", "3 maja 1921 roku" to "trzeciego maja tysiąc dziewięćset dwudziestego pierwszego roku")
        check(RU, "3 мая" to "третьего мая", "21 мая 1923 года" to "двадцать первого мая тысяча девятьсот двадцать третьего года",
            "в 1923 году" to "в тысяча девятьсот двадцать третьем году", "в 1840 году" to "в тысяча восемьсот сороковом году")
        check(UK, "3 травня" to "третього травня", "у 1923 році" to "у тисяча дев'ятсот двадцять третьому році")
        check(FR, "le 1er mai" to "le premier mai", "la 1re fois" to "la première fois", "au 19e siècle" to "au dix-neuvième siècle", "le 5ème" to "le cinquième")
        check(NL, "de 19e eeuw" to "de negentiende eeuw", "het 1ste" to "het eerste", "de 20ste" to "de twintigste")
        check(SV, "den 3:e maj" to "den tredje maj")
        check(PT, "o 1º dia, a 2ª vez" to "o primeiro dia, a segunda vez")
        check(IT, "il 1º maggio" to "il primo maggio")
    }

    /** speakText keeps its digits: spelling is the engine's last step, so no golden file and no pipeline version moves. */
    @Test
    fun speakTextIsNotTouched() {
        for (language in BookLanguage.entries - TR) assertEquals("x 1923 x", SpeechNormalizer.normalize("x 1923 x", language))
    }
}
