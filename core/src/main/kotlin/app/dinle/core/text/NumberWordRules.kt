package app.dinle.core.text

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.NumberWords.Companion.list
import app.dinle.core.text.NumberWords.Companion.steps

/**
 * The numbers of the languages whose digits the main voice garbles, as [NumberWords] rules. The form is the one used for
 * counting (masculine). Where a year is read in hundreds ("nittonhundratjugotre"), 1100 to 1999 always are.
 */
internal object NumberWordRules {
    fun of(language: BookLanguage): NumberWords? = when (language) {
        BookLanguage.EN, BookLanguage.TR, BookLanguage.AR -> null // read well; TurkishNumbers; ArabicNumbers
        BookLanguage.ES -> spanish
        BookLanguage.DE -> german
        BookLanguage.FR -> french
        BookLanguage.PT -> portuguese
        BookLanguage.ID -> indonesian
        BookLanguage.VI -> vietnamese
        BookLanguage.SV -> swedish
        BookLanguage.DA -> danish
        BookLanguage.FI -> finnish
        BookLanguage.IT -> italian
        BookLanguage.NL -> dutch
        BookLanguage.PL -> polish
        BookLanguage.CS -> czech
        BookLanguage.HU -> hungarian
        BookLanguage.HR -> croatian
        BookLanguage.RO -> romanian
        BookLanguage.UK -> ukrainian
        BookLanguage.RU -> russian
        BookLanguage.HI -> hindi
    }

    private val spanish by lazy {
        NumberWords(
            list("cero uno dos tres cuatro cinco seis siete ocho nueve diez once doce trece catorce quince dieciséis diecisiete " +
                "dieciocho diecinueve veinte veintiuno veintidós veintitrés veinticuatro veinticinco veintiséis veintisiete " +
                "veintiocho veintinueve") + ";" +
                steps("treinta cuarenta cincuenta sesenta setenta ochenta noventa", 10, 3, "[ y >>]") +
                ";100:cien;101/100:ciento >>;" +
                steps("doscientos trescientos cuatrocientos quinientos seiscientos setecientos ochocientos novecientos", 100, 2, "[ >>]") +
                ";1000:mil[ >>];2000:<n< mil[ >>];1000000:un millón[ >>];2000000:<n< millones[ >>]",
            mapOf('n' to "1:un;21:veintiún"),
        )
    }

    // A year's hundreds stand apart: "neunzehnhundertdreiundzwanzig" in one word was sometimes misheard.
    private val german by lazy {
        NumberWords(
            list("null eins zwei drei vier fünf sechs sieben acht neun zehn elf zwölf dreizehn vierzehn fünfzehn sechzehn " +
                "siebzehn achtzehn neunzehn") + ";" +
                "20:[>u>]zwanzig;30:[>u>]dreißig;40:[>u>]vierzig;50:[>u>]fünfzig;60:[>u>]sechzig;70:[>u>]siebzig;" +
                "80:[>u>]achtzig;90:[>u>]neunzig;100:einhundert[>>];200:<<hundert[>>];1000:eintausend[>>];" +
                "1100/100:<<hundert[ >>];2000:<n<tausend[>>];1000000:eine Million[ >>];2000000:<n< Millionen[ >>];" +
                "1000000000:eine Milliarde[ >>];2000000000:<n< Milliarden[ >>]",
            mapOf('u' to "1:einund;2..9:==und", 'n' to "1:ein"),
        )
    }

    private val french by lazy {
        NumberWords(
            list("zéro un deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize") +
                ";17:dix->>;" + steps("vingt trente quarante cinquante", 10, 2, "[->t>]") +
                ";60/20:soixante[->t>];80/20:quatre-vingt[->>|s];100:cent[ >>];200:<< cent[ >>|s];1000:mille[ >>];" +
                "2000:<c< mille[ >>];1000000:<< million[ >>];2000000:<< millions[ >>];1000000000:<< milliard[ >>];" +
                "2000000000:<< milliards[ >>]",
            // "vingt et un" is written here with hyphens, as since 1990; before "mille" neither 80 nor 200 takes an s.
            mapOf('t' to "1:et-un;11:et-onze", 'c' to "80:quatre-vingt;200..999/100:<< cent[ >>]"),
        )
    }

    private val portuguese by lazy {
        NumberWords(
            list("zero um dois três quatro cinco seis sete oito nove dez onze doze treze catorze quinze dezesseis dezessete " +
                "dezoito dezenove") + ";" +
                steps("vinte trinta quarenta cinquenta sessenta setenta oitenta noventa", 10, 2, "[ e >>]") +
                ";100:cem;101/100:cento e >>;" +
                steps("duzentos trezentos quatrocentos quinhentos seiscentos setecentos oitocentos novecentos", 100, 2, "[ e >>]") +
                ";1000:mil[&>>];2000:<< mil[&>>];1000000:um milhão[&>>];2000000:<< milhões[&>>];" +
                "1000000000:um bilhão[&>>];2000000000:<< bilhões[&>>]",
        )
    }

    private val italian by lazy {
        val tenWords = "venti trenta quaranta cinquanta sessanta settanta ottanta novanta".split(' ')
        // "ventuno", "ventotto": the ten loses its vowel, and so does a hundred before "otto" and "ottanta".
        val tens = tenWords.withIndex().joinToString(";") { (i, word) ->
            val ten = (i + 2) * 10
            "$ten:$word[>t>];${ten + 1}:${word.dropLast(1)}uno;${ten + 2}/10:$word>t>;" +
                "${ten + 8}:${word.dropLast(1)}otto;${ten + 9}/10:$word>t>"
        }
        val hundreds = "cento duecento trecento quattrocento cinquecento seicento settecento ottocento novecento".split(' ')
            .withIndex().joinToString(";") { (i, word) ->
                val hundred = (i + 1) * 100
                "$hundred:$word[>t>];${hundred + 8}:${word.dropLast(1)}otto;${hundred + 9}/100:$word>t>;" +
                    "${hundred + 80}/100:${word.dropLast(1)}>t>;${hundred + 90}/100:$word>t>"
            }
        val beforeThousand = tenWords.withIndex().joinToString(";") { (i, word) -> "${(i + 2) * 10 + 1}:${word.dropLast(1)}un" }
        NumberWords(
            list("zero uno due tre quattro cinque sei sette otto nove dieci undici dodici tredici quattordici quindici sedici " +
                "diciassette diciotto diciannove") + ";$tens;$hundreds;1000:mille[>t>];2000:<m<mila[>t>];" +
                "1000000:un milione[ >>];2000000:<< milioni[ >>];1000000000:un miliardo[ >>];2000000000:<< miliardi[ >>]",
            mapOf('t' to "3:tré", 'm' to beforeThousand),
        )
    }

    private val romanian by lazy {
        NumberWords(
            list("zero unu doi trei patru cinci șase șapte opt nouă zece unsprezece doisprezece treisprezece paisprezece " +
                "cincisprezece șaisprezece șaptesprezece optsprezece nouăsprezece") + ";" +
                steps("douăzeci treizeci patruzeci cincizeci șaizeci șaptezeci optzeci nouăzeci", 10, 2, "[ și >>]") +
                ";100:o sută[ >>];200:<f< sute[ >>];1000:o mie[ >>];2000:<f< {mie|mii|de mii}[ >>];" +
                "1000000:un milion[ >>];2000000:<f< {milion|milioane|de milioane}[ >>];" +
                "1000000000:un miliard[ >>];2000000000:<f< {miliard|miliarde|de miliarde}[ >>]",
            mapOf('f' to "1:una;2:două;12:douăsprezece"),
            NumberWords.ROMANIAN,
        )
    }

    private val indonesian by lazy {
        NumberWords(
            list("nol satu dua tiga empat lima enam tujuh delapan sembilan sepuluh sebelas") +
                ";12:>> belas;20:<< puluh[ >>];100:seratus[ >>];200:<< ratus[ >>];1000:seribu[ >>];2000:<< ribu[ >>];" +
                "1000000:<< juta[ >>];1000000000:<< miliar[ >>]",
        )
    }

    private val vietnamese by lazy {
        // "ngàn", the southern word for a thousand, comes out clearer than "nghìn".
        NumberWords(
            list("không một hai ba bốn năm sáu bảy tám chín") +
                ";10:mười[ >t>];20:<< mươi[ >u>];100:<< trăm[ >h>];1000:<< ngàn[ >z>];1000000:<< triệu[ >z>];" +
                "1000000000:<< tỷ[ >z>]",
            mapOf(
                't' to "5:lăm",
                'u' to "1:mốt;4:tư;5:lăm",
                'h' to "1..9:lẻ ==",
                'z' to "1..9:không trăm lẻ ==;10..99:không trăm ==",
            ),
        )
    }

    private val swedish by lazy {
        NumberWords(
            list("noll ett två tre fyra fem sex sju åtta nio tio elva tolv tretton fjorton femton sexton sjutton arton nitton") +
                ";" + steps("tjugo trettio fyrtio femtio sextio sjuttio åttio nittio", 10, 2, "[>>]") +
                ";100:etthundra[>>];200:<<hundra[>>];1000:ettusen[ >>];1100/100:<<hundra[>>];2000:<x<tusen[ >>];" +
                "1000000:en miljon[ >>];2000000:<< miljoner[ >>];1000000000:en miljard[ >>];2000000000:<< miljarder[ >>]",
            mapOf('x' to "1:et"), // "tjugoettusen": never three t
        )
    }

    // "treogtyve" and "nitten hundrede" are written so that the voice says them clearly: of the forms tried, the one with the
    // units apart and the hundreds together came back right most often. A listener hears the same words.
    private val danish by lazy {
        NumberWords(
            list("nul en to tre fire fem seks syv otte ni ti elleve tolv tretten fjorten femten seksten sytten atten nitten") +
                ";20:[>> og ]tyve;30:[>> og ]tredive;40:[>> og ]fyrre;50:[>> og ]halvtreds;60:[>> og ]tres;70:[>> og ]halvfjerds;" +
                "80:[>> og ]firs;90:[>> og ]halvfems;100:et hundrede[ og >m>];200:<< hundrede[ og >m>];1000:et tusind[ >o>];" +
                "1100/100:<<hundrede[ og >m>];2000:<< tusind[ >o>];1000000:en million[ >o>];2000000:<< millioner[ >o>];" +
                "1000000000:en milliard[ >o>];2000000000:<< milliarder[ >o>]",
            mapOf('o' to "1..99:og ==") // `>m>` ends the variant: a hundred brings its own "og",
        )
    }

    // Hundreds stand apart for the same reason: "tuhatyhdeksänsataakaksikymmentäkolme" lost syllables.
    private val finnish by lazy {
        NumberWords(
            list("nolla yksi kaksi kolme neljä viisi kuusi seitsemän kahdeksan yhdeksän kymmenen") +
                ";11:>>toista;20:<<kymmentä[>>];100:sata[ >>];200:<<sataa[ >>];1000:tuhat[ >>];2000:<<tuhatta[ >>];" +
                "1000000:miljoona[ >>];2000000:<< miljoonaa[ >>];1000000000:miljardi[ >>];2000000000:<< miljardia[ >>]",
        )
    }

    private val dutch by lazy {
        NumberWords(
            list("nul een twee drie vier vijf zes zeven acht negen tien elf twaalf dertien veertien vijftien zestien zeventien " +
                "achttien negentien") + ";" +
                "20:[>e>]twintig;30:[>e>]dertig;40:[>e>]veertig;50:[>e>]vijftig;60:[>e>]zestig;70:[>e>]zeventig;" +
                "80:[>e>]tachtig;90:[>e>]negentig;100:honderd[>>];200:<<honderd[>>];1000:duizend[ >>];" +
                "1100/100:<<honderd[>>];2000:<<duizend[ >>];1000000:<< miljoen[ >>];1000000000:<< miljard[ >>]",
            mapOf('e' to "1:eenen;2:tweeën;3:drieën;4..9:==en"),
        )
    }

    private val polish by lazy {
        NumberWords(
            list("zero jeden dwa trzy cztery pięć sześć siedem osiem dziewięć dziesięć jedenaście dwanaście trzynaście czternaście " +
                "piętnaście szesnaście siedemnaście osiemnaście dziewiętnaście") + ";" +
                steps("dwadzieścia trzydzieści czterdzieści pięćdziesiąt sześćdziesiąt siedemdziesiąt osiemdziesiąt " +
                    "dziewięćdziesiąt", 10, 2, "[ >>]") + ";" +
                steps("sto dwieście trzysta czterysta pięćset sześćset siedemset osiemset dziewięćset", 100, 1, "[ >>]") +
                ";1000:tysiąc[ >>];2000:<< {tysiąc|tysiące|tysięcy}[ >>];1000000:milion[ >>];" +
                "2000000:<< {milion|miliony|milionów}[ >>];1000000000:miliard[ >>];" +
                "2000000000:<< {miliard|miliardy|miliardów}[ >>]",
            plural = NumberWords.POLISH,
        )
    }

    private val czech by lazy {
        NumberWords(
            list("nula jedna dva tři čtyři pět šest sedm osm devět deset jedenáct dvanáct třináct čtrnáct patnáct šestnáct " +
                "sedmnáct osmnáct devatenáct") + ";" +
                steps("dvacet třicet čtyřicet padesát šedesát sedmdesát osmdesát devadesát", 10, 2, "[ >>]") + ";" +
                steps("sto dvě_stě tři_sta čtyři_sta pět_set šest_set sedm_set osm_set devět_set", 100, 1, "[ >>]") +
                ";1000:tisíc[ >>];2000:<m< {tisíc|tisíce|tisíc}[ >>];1000000:milion[ >>];" +
                "2000000:<m< {milion|miliony|milionů}[ >>];1000000000:miliarda[ >>];" +
                "2000000000:<f< {miliarda|miliardy|miliard}[ >>]",
            mapOf('m' to "1:jeden", 'f' to "2:dvě"),
            NumberWords.CZECH,
        )
    }

    private val hungarian by lazy {
        NumberWords(
            list("nulla egy kettő három négy öt hat hét nyolc kilenc tíz") +
                ";11:tizen>>;20:húsz;21/10:huszon>>;" +
                steps("harminc negyven ötven hatvan hetven nyolcvan kilencven", 10, 3, "[>>]") +
                ";100:száz[>>];200:<n<száz[>>];1000:ezer[>>];2000:<n<ezer[->>];1000000:<n<millió[->>];1000000000:<n<milliárd[->>]",
            mapOf('n' to "2:két"),
        )
    }

    private val croatian by lazy {
        NumberWords(
            list("nula jedan dva tri četiri pet šest sedam osam devet deset jedanaest dvanaest trinaest četrnaest petnaest " +
                "šesnaest sedamnaest osamnaest devetnaest") + ";" +
                steps("dvadeset trideset četrdeset pedeset šezdeset sedamdeset osamdeset devedeset", 10, 2, "[ >>]") + ";" +
                steps("sto dvjesto tristo četiristo petsto šesto sedamsto osamsto devetsto", 100, 1, "[ >>]") +
                ";1000:tisuću[ >>];2000:<f< {tisuća|tisuće|tisuća}[ >>];1000000:milijun[ >>];" +
                "2000000:<< {milijun|milijuna|milijuna}[ >>];1000000000:milijarda[ >>];" +
                "2000000000:<f< {milijarda|milijarde|milijardi}[ >>]",
            mapOf('f' to "1:jedna;2:dvije"),
            NumberWords.EAST_SLAVIC,
        )
    }

    private val ukrainian by lazy {
        NumberWords(
            list("нуль один два три чотири п'ять шість сім вісім дев'ять десять одинадцять дванадцять тринадцять чотирнадцять " +
                "п'ятнадцять шістнадцять сімнадцять вісімнадцять дев'ятнадцять") + ";" +
                steps("двадцять тридцять сорок п'ятдесят шістдесят сімдесят вісімдесят дев'яносто", 10, 2, "[ >>]") + ";" +
                steps("сто двісті триста чотириста п'ятсот шістсот сімсот вісімсот дев'ятсот", 100, 1, "[ >>]") +
                ";1000:тисяча[ >>];2000:<f< {тисяча|тисячі|тисяч}[ >>];1000000:мільйон[ >>];" +
                "2000000:<< {мільйон|мільйони|мільйонів}[ >>];1000000000:мільярд[ >>];" +
                "2000000000:<< {мільярд|мільярди|мільярдів}[ >>]",
            mapOf('f' to "1:одна;2:дві"),
            NumberWords.EAST_SLAVIC,
        )
    }

    private val russian by lazy {
        NumberWords(
            list("ноль один два три четыре пять шесть семь восемь девять десять одиннадцать двенадцать тринадцать четырнадцать " +
                "пятнадцать шестнадцать семнадцать восемнадцать девятнадцать") + ";" +
                steps("двадцать тридцать сорок пятьдесят шестьдесят семьдесят восемьдесят девяносто", 10, 2, "[ >>]") + ";" +
                steps("сто двести триста четыреста пятьсот шестьсот семьсот восемьсот девятьсот", 100, 1, "[ >>]") +
                ";1000:тысяча[ >>];2000:<f< {тысяча|тысячи|тысяч}[ >>];1000000:миллион[ >>];" +
                "2000000:<< {миллион|миллиона|миллионов}[ >>];1000000000:миллиард[ >>];" +
                "2000000000:<< {миллиард|миллиарда|миллиардов}[ >>]",
            mapOf('f' to "1:одна;2:две"),
            NumberWords.EAST_SLAVIC,
        )
    }

    private val hindi by lazy {
        NumberWords(
            list(
                "शून्य एक दो तीन चार पाँच छह सात आठ नौ दस ग्यारह बारह तेरह चौदह पन्द्रह सोलह सत्रह अठारह उन्नीस " +
                    "बीस इक्कीस बाईस तेईस चौबीस पच्चीस छब्बीस सत्ताईस अट्ठाईस उनतीस तीस इकतीस बत्तीस तैंतीस चौंतीस पैंतीस छत्तीस सैंतीस अड़तीस उनतालीस " +
                    "चालीस इकतालीस बयालीस तैंतालीस चौवालीस पैंतालीस छियालीस सैंतालीस अड़तालीस उनचास पचास इक्यावन बावन तिरेपन चौवन पचपन छप्पन सत्तावन अट्ठावन उनसठ " +
                    "साठ इकसठ बासठ तिरेसठ चौंसठ पैंसठ छियासठ सड़सठ अड़सठ उनहत्तर सत्तर इकहत्तर बहत्तर तिहत्तर चौहत्तर पचहत्तर छिहत्तर सतहत्तर अठहत्तर उनासी " +
                    "अस्सी इक्यासी बयासी तिरासी चौरासी पचासी छियासी सत्तासी अट्ठासी नवासी नब्बे इक्यानबे बानबे तिरानबे चौरानबे पचानबे छियानबे सत्तानबे अट्ठानबे निन्यानबे",
            ) + ";100:<< सौ[ >>];1000:<< हज़ार[ >>];1100/100:<< सौ[ >>];2000:<< हज़ार[ >>];" +
                "100000:<< लाख[ >>];10000000:<< करोड़[ >>];1000000000:<< अरब[ >>]",
        )
    }
}
