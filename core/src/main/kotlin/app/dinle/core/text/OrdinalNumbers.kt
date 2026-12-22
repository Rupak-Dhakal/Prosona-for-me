package app.dinle.core.text

import app.dinle.core.model.BookLanguage

/**
 * Where a language writes an ordinal in figures: "3. října", "le 1er mai", "3 maja", "в 1923 году". Read as a cardinal,
 * the first two would also leave a stray dot or suffix in the spoken sentence. The cases covered are the everyday ones,
 * dates, years and centuries; any other number stays a cardinal.
 */
internal object OrdinalNumbers {
    /** 1 to 19, then 20, 30 … 90. */
    private fun table(words: String): Map<Int, String> =
        words.split(' ').withIndex().associate { (i, word) -> (if (i < 19) i + 1 else (i - 17) * 10) to word }

    private val czech by lazy {
        table("první druhý třetí čtvrtý pátý šestý sedmý osmý devátý desátý jedenáctý dvanáctý třináctý čtrnáctý patnáctý " +
            "šestnáctý sedmnáctý osmnáctý devatenáctý dvacátý třicátý")
    }
    private val croatian by lazy {
        table("prvi drugi treći četvrti peti šesti sedmi osmi deveti deseti jedanaesti dvanaesti trinaesti četrnaesti " +
            "petnaesti šesnaesti sedamnaesti osamnaesti devetnaesti dvadeseti trideseti")
    }
    private val polish by lazy {
        table("pierwszy drugi trzeci czwarty piąty szósty siódmy ósmy dziewiąty dziesiąty jedenasty dwunasty trzynasty " +
            "czternasty piętnasty szesnasty siedemnasty osiemnasty dziewiętnasty dwudziesty trzydziesty czterdziesty " +
            "pięćdziesiąty sześćdziesiąty siedemdziesiąty osiemdziesiąty dziewięćdziesiąty")
    }
    private val danish by lazy {
        table("første anden tredje fjerde femte sjette syvende ottende niende tiende ellevte tolvte trettende fjortende " +
            "femtende sekstende syttende attende nittende tyvende tredivte")
    }
    private val finnish by lazy {
        table("ensimmäinen toinen kolmas neljäs viides kuudes seitsemäs kahdeksas yhdeksäs kymmenes yhdestoista " +
            "kahdestoista kolmastoista neljästoista viidestoista kuudestoista seitsemästoista kahdeksastoista " +
            "yhdeksästoista kahdeskymmenes kolmaskymmenes")
    }
    private val hungarian by lazy {
        table("első második harmadik negyedik ötödik hatodik hetedik nyolcadik kilencedik tizedik tizenegyedik " +
            "tizenkettedik tizenharmadik tizennegyedik tizenötödik tizenhatodik tizenhetedik tizennyolcadik " +
            "tizenkilencedik huszadik harmincadik")
    }

    // Genitive, the case of a date; the locative of a year is made from it.
    private val russian by lazy {
        table("первого второго третьего четвёртого пятого шестого седьмого восьмого девятого десятого одиннадцатого " +
            "двенадцатого тринадцатого четырнадцатого пятнадцатого шестнадцатого семнадцатого восемнадцатого девятнадцатого " +
            "двадцатого тридцатого сорокового пятидесятого шестидесятого семидесятого восьмидесятого девяностого")
    }
    private val ukrainian by lazy {
        table("першого другого третього четвертого п'ятого шостого сьомого восьмого дев'ятого десятого одинадцятого " +
            "дванадцятого тринадцятого чотирнадцятого п'ятнадцятого шістнадцятого сімнадцятого вісімнадцятого " +
            "дев'ятнадцятого двадцятого тридцятого сорокового п'ятдесятого шістдесятого сімдесятого вісімдесятого " +
            "дев'яностого")
    }

    private val dotted = Regex("(?<![\\d.,])(\\d{1,2})\\.(?=\\s+(\\p{L}+))")
    private val czechMonths = setOf("ledna", "února", "března", "dubna", "května", "června", "července", "srpna", "září",
        "října", "listopadu", "prosince")
    private val croatianMonths = setOf("siječnja", "veljače", "ožujka", "travnja", "svibnja", "lipnja", "srpnja", "kolovoza",
        "rujna", "listopada", "studenoga", "studenog", "prosinca")

    private val polishDate = Regex("(?<![\\d.,])(\\d{1,2})(?= (?:stycznia|lutego|marca|kwietnia|maja|czerwca|lipca|sierpnia|" +
        "września|października|listopada|grudnia)(?!\\p{L}))")
    private val russianDate = Regex("(?<![\\d.,])(\\d{1,2})(?= (?:января|февраля|марта|апреля|мая|июня|июля|августа|сентября|" +
        "октября|ноября|декабря)(?!\\p{L}))")
    private val ukrainianDate = Regex("(?<![\\d.,])(\\d{1,2})(?= (?:січня|лютого|березня|квітня|травня|червня|липня|серпня|" +
        "вересня|жовтня|листопада|грудня)(?!\\p{L}))")
    private val polishYear = Regex("(?<!\\p{L})((?:[Ww]|[Pp]o|[Oo]) )?(?<![\\d.,])(\\d{4})(?= roku(?!\\p{L}))")
    private val russianYear = Regex("(?<![\\d.,])(\\d{4})(?= (году|года)(?!\\p{L}))")
    private val ukrainianYear = Regex("(?<![\\d.,])(\\d{4})(?= (році|року)(?!\\p{L}))")

    private val frenchSuffix = Regex("(?<![\\p{L}\\d.,])(\\d{1,2})(ers?|res?|ères?|èmes?|emes?|es?)(?!\\p{L})")
    private val dutchSuffix = Regex("(?<![\\p{L}\\d.,])(\\d{1,2})(?:e|de|ste)(?!\\p{L})")
    private val swedishSuffix = Regex("(?<![\\p{L}\\d.,])(\\d{1,2}):[ae](?!\\p{L})")
    private val degree = Regex("(?<![\\p{L}\\d.,])(\\d+)\\.?([ºª°])(?!\\s?[CF]\\b)")
    /** "năm 1923" is read figure by figure; a round hundred is not. */
    private val vietnameseYear = Regex("(?<=(?<!\\p{L})[Nn]ăm )1[1-9](?!00)\\d{2}(?![\\d]|[.,]\\d)")
    private val hungarianDay = Regex("(?<![\\d.,])(\\d{1,2})-j?([áé]n)(?!\\p{L})")

    private val swedish = "första andra tredje fjärde femte sjätte sjunde åttonde nionde tionde elfte tolfte".split(' ')
    private val portuguese = "primeir segund terceir quart quint sext sétim oitav non décim".split(' ')
    private val italian = "prim second terz quart quint sest settim ottav non decim".split(' ')

    /** [text] with those numbers in words; the rest is left for [NumberSpeller]. */
    fun spell(text: String, language: BookLanguage, words: NumberWords): String = when (language) {
        BookLanguage.DE -> dotted.replace(text) { m ->
            val before = text.substring(0, m.range.first).trimEnd().substringAfterLast(' ')
            german(m.groupValues[1].toInt(), before, words) ?: m.value
        }
        BookLanguage.DA -> lowercaseDotted(text) { n, _ ->
            danish[n] ?: danish[n / 10 * 10]?.let { words.cardinal((n % 10).toLong()) + " og " + it }
        }
        BookLanguage.FI -> lowercaseDotted(text) { n, _ -> finnish[n] ?: finnish[n / 10 * 10]?.plus(finnish.getValue(n % 10)) }
        BookLanguage.CS -> lowercaseDotted(text) { n, next ->
            both(czech, n)?.let { if (next in czechMonths) czechGenitive(it) else it }
        }
        BookLanguage.HR -> lowercaseDotted(text) { n, next ->
            lastOnly(croatian, n.toLong(), words)?.let { if (next in croatianMonths) croatianGenitive(it) else it }
        }
        BookLanguage.HU -> hungarianDay.replace(lowercaseDotted(text) { n, _ -> hungarian(n) }) { m ->
            val n = m.groupValues[1].toInt()
            if (n == 1) "elsején" else hungarian(n)?.plus(m.groupValues[2]) ?: m.value
        }
        BookLanguage.PL -> {
            val dated = polishDate.replace(lowercaseDotted(text) { n, _ -> both(polish, n)?.let(::polishGenitive) }) { m ->
                both(polish, m.groupValues[1].toInt())?.let(::polishGenitive) ?: m.value
            }
            polishYear.replace(dated) { m ->
                val year = polishYear(m.groupValues[2].toLong(), words) ?: return@replace m.value
                m.groupValues[1] + if (m.groupValues[1].isEmpty()) year else year.replace(Regex("ego(?= |$)"), "ym").replace("iym", "im")
            }
        }
        BookLanguage.RU -> years(dates(text, russianDate, russian, words), russianYear, russian, words, "году") {
            it.removeSuffix("го") + "м"
        }
        BookLanguage.UK -> years(dates(text, ukrainianDate, ukrainian, words), ukrainianYear, ukrainian, words, "році") {
            it.removeSuffix("го") + "му"
        }
        BookLanguage.FR -> frenchSuffix.replace(text) { m -> french(m.groupValues[1].toInt(), m.groupValues[2], words) ?: m.value }
        BookLanguage.NL -> dutchSuffix.replace(text) { m -> dutch(m.groupValues[1].toInt(), words) ?: m.value }
        BookLanguage.SV -> swedishSuffix.replace(text) { m -> swedish.getOrNull(m.groupValues[1].toInt() - 1) ?: m.groupValues[1] }
        BookLanguage.VI -> vietnameseYear.replace(text) { m -> m.value.map { words.cardinal(it.digitToInt().toLong()) }.joinToString(" ") }
        BookLanguage.PT -> withDegree(text, portuguese)
        BookLanguage.IT -> withDegree(text, italian)
        else -> text
    }

    /** "3. maj": in these languages a dot before a lowercase word marks an ordinal, whatever its size. */
    private inline fun lowercaseDotted(text: String, crossinline word: (Int, String) -> String?): String =
        dotted.replace(text) { m ->
            val next = m.groupValues[2]
            if (next[0].isLowerCase()) word(m.groupValues[1].toInt(), next) ?: m.value else m.value
        }

    /** "der dritte", "am dritten": the article decides the ending. */
    private fun german(n: Int, before: String, words: NumberWords): String? {
        if (n == 0) return null
        val stem = when (n) {
            1 -> "erst"
            3 -> "dritt"
            7 -> "siebt"
            8 -> "acht"
            else -> words.cardinal(n.toLong()) + if (n < 20) "t" else "st"
        }
        return stem + if (before.lowercase() in setOf("der", "die", "das")) "e" else "en"
    }

    private fun french(n: Int, suffix: String, words: NumberWords): String? {
        if (n == 0) return null
        val plural = if (suffix.endsWith("s")) "s" else ""
        if (n == 1) return (if (suffix.startsWith("er")) "premier" else "première") + plural
        if (suffix.startsWith("er") || suffix.startsWith("r") || suffix.startsWith("èr")) return null
        val cardinal = words.cardinal(n.toLong())
        val stem = when {
            cardinal.endsWith("cinq") -> cardinal + "u"
            cardinal.endsWith("neuf") -> cardinal.dropLast(1) + "v"
            cardinal.endsWith("quatre-vingts") -> cardinal.dropLast(1)
            else -> cardinal.removeSuffix("e")
        }
        return stem + "ième" + plural
    }

    private fun dutch(n: Int, words: NumberWords): String? = when {
        n == 0 -> null
        n == 1 -> "eerste"
        n == 3 -> "derde"
        else -> words.cardinal(n.toLong()) + if (n < 20 && n != 8) "de" else "ste"
    }

    private fun hungarian(n: Int): String? = hungarian[n] ?: when (n / 10) {
        2 -> "huszon"
        3 -> "harminc"
        else -> null
    }?.plus(
        when (n % 10) {
            1 -> "egyedik"
            2 -> "kettedik"
            else -> hungarian.getValue(n % 10)
        },
    )

    /** Portuguese and Italian "1º", "2ª" to ten; above that only the sign goes. */
    private fun withDegree(text: String, stems: List<String>): String = degree.replace(text) { m ->
        val digits = m.groupValues[1]
        val stem = digits.toIntOrNull()?.let { stems.getOrNull(it - 1) }
        when {
            m.groupValues[2] == "°" && stem == null -> m.value
            stem == null -> digits
            else -> stem + if (m.groupValues[2] == "ª") "a" else "o"
        }
    }

    /** "dwudziesty pierwszy": both words are ordinals. */
    private fun both(table: Map<Int, String>, n: Int): String? =
        table[n] ?: table[n / 10 * 10]?.let { tens -> table[n % 10]?.let { "$tens $it" } }

    /** "двадцать первого", "dvadeset prvi": only the last word is one. Null for a round hundred or thousand. */
    private fun lastOnly(table: Map<Int, String>, n: Long, words: NumberWords): String? {
        val end = (n % 100).toInt()
        val ordinal = table[end]
        val (lead, last) = when {
            ordinal != null -> n - end to ordinal
            else -> n - end % 10 to (table[end % 10] ?: return null)
        }
        return if (lead == 0L) last else "${words.cardinal(lead)} $last"
    }

    private fun polishYear(n: Long, words: NumberWords): String? {
        val end = (n % 100).toInt()
        val ordinal = both(polish, end)?.let(::polishGenitive) ?: return null
        return if (n - end == 0L) ordinal else "${words.cardinal(n - end)} $ordinal"
    }

    private fun dates(text: String, pattern: Regex, table: Map<Int, String>, words: NumberWords): String =
        pattern.replace(text) { m -> lastOnly(table, m.groupValues[1].toLong(), words) ?: m.value }

    private inline fun years(
        text: String,
        pattern: Regex,
        table: Map<Int, String>,
        words: NumberWords,
        locative: String,
        crossinline toLocative: (String) -> String,
    ): String = pattern.replace(text) { m ->
        val genitive = lastOnly(table, m.groupValues[1].toLong(), words) ?: return@replace m.value
        if (m.groupValues[2] == locative) toLocative(genitive) else genitive
    }

    private fun czechGenitive(words: String): String =
        words.split(' ').joinToString(" ") { if (it.endsWith("í")) it + "ho" else it.dropLast(1) + "ého" }

    private fun croatianGenitive(words: String): String = words.dropLast(1) + if (words.endsWith("ći")) "eg" else "og"

    private fun polishGenitive(words: String): String =
        words.split(' ').joinToString(" ") { if (it.endsWith("i")) it + "ego" else it.dropLast(1) + "ego" }
}
