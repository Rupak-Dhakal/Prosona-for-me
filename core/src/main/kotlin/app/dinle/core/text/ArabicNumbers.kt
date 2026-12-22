package app.dinle.core.text

/**
 * Spells the numbers of an Arabic sentence for the Supertonic model, which garbles digits of either kind ("1947",
 * "١٩٤٧") and reads the words well. Piper is not given this: espeak-ng reads digits itself, and better than bare words.
 *
 * The gender and case of the counted noun are not known here, so numbers take the counting form with ة and the oblique
 * case ("سبعة وأربعين"), which is how they are read out in everyday standard Arabic.
 */
object ArabicNumbers {
    private const val D = "[0-9٠-٩۰-۹]"
    private const val MAX_DIGITS = 9
    private const val POINT = " فاصلة "

    private val ones = listOf("صفر", "واحد", "اثنين", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة", "عشرة")
    private val tens = listOf("عشرين", "ثلاثين", "أربعين", "خمسين", "ستين", "سبعين", "ثمانين", "تسعين")
    private val hundreds = listOf("مئة", "مئتين", "ثلاثمئة", "أربعمئة", "خمسمئة", "ستمئة", "سبعمئة", "ثمانمئة", "تسعمئة")

    private val anyDigit = Regex(D)
    private val grouped = Regex("(?<!$D|$D[.,٫٬])$D{1,3}(?:[,٬]$D{3})+(?![,٬]?$D)")
    private val percentBefore = Regex("[%٪]\\s?($D+(?:[.,٫]$D+)?)")
    private val percentAfter = Regex("(?<=$D)\\s?[%٪]")
    private val range = Regex("(?<!$D|[-–/.])($D{1,4})[-–]($D{1,4})(?!$D|[-–/.]$D)")
    private val clock = Regex("(?<!$D|:)($D{1,2}):($D{2})(?!$D|:)")
    private val datePart = Regex("(?<=$D)/(?=$D)")
    private val hijri = Regex("(?<=$D)\\s?ه(?![\\p{L}\\p{M}])")
    private val gregorian = Regex("(?<!$D)([1١]$D{3}|[2٢][0٠]$D{2})م(?![\\p{L}\\p{M}])")
    private val number = Regex("(?<!$D[.,٫])($D+)[.,٫]($D+)(?![.,٫]?$D)|($D+)")

    /** What is written around a number, for either engine: "1990–1995" is a range, "1445 هـ" and "1990م" are years. */
    fun units(text: String): String {
        if (!anyDigit.containsMatchIn(text)) return text
        return text
            .replace(range) { m -> "${m.groupValues[1]} إلى ${m.groupValues[2]}" }
            .replace(hijri, " هجري")
            .replace(gregorian) { m -> "${m.groupValues[1]} ميلادي" }
    }

    /** [text] with its numbers in words. Text without a digit is returned as it is. */
    fun spell(text: String): String {
        if (!anyDigit.containsMatchIn(text)) return text
        val prepared = text
            .replace(grouped) { m -> m.value.filter(Char::isDigit) }
            .replace(percentBefore) { m -> "${m.groupValues[1]} بالمئة" }
            .replace(percentAfter, " بالمئة")
            .replace(clock) { m -> "${m.groupValues[1]} و${m.groupValues[2]}" }
            .replace(datePart, " ")
        return number.replace(prepared) { m ->
            val (whole, fraction, plain) = m.destructured
            val spoken = if (plain.isNotEmpty()) words(plain) else words(whole) + POINT + words(fraction)
            // "و25" keeps its prefix; a letter of another script, or one right after the number, is a word of its own.
            val before = prepared.getOrNull(m.range.first - 1)
            val after = prepared.getOrNull(m.range.last + 1)
            val lead = if (before != null && before.isLetter() && before !in '\u0620'..'\u064A') " " else ""
            lead + spoken + if (after != null && after.isLetter()) " " else ""
        }
    }

    /** A number in words; one with a leading zero, or too long to be a quantity (a phone number), digit by digit. */
    private fun words(digits: String): String {
        val values = digits.map { Character.digit(it, 10) }
        if (values.size > MAX_DIGITS || (values.size > 1 && values[0] == 0)) return values.joinToString(" ") { ones[it] }
        return cardinal(values.fold(0) { n, d -> n * 10 + d })
    }

    fun cardinal(n: Int): String {
        require(n >= 0) { "negative: $n" }
        if (n == 0) return ones[0]
        return listOfNotNull(
            scaled(n / 1_000_000, "مليون", "مليونين", "ملايين"),
            scaled(n / 1000 % 1000, "ألف", "ألفين", "آلاف"),
            (n % 1000).takeIf { it > 0 }?.let(::below1000),
        ).joinToString(" و")
    }

    /** "ألف", "ألفين", "ثلاثة آلاف", "أحد عشر ألف", "مئتي ألف". */
    private fun scaled(count: Int, one: String, two: String, few: String): String? = when {
        count == 0 -> null
        count == 1 -> one
        count == 2 -> two
        count == 200 -> "مئتي $one"
        count % 100 in 3..10 -> "${below1000(count)} $few"
        else -> "${below1000(count)} $one"
    }

    private fun below1000(n: Int): String {
        val parts = ArrayList<String>(3)
        if (n >= 100) parts += hundreds[n / 100 - 1]
        val rest = n % 100
        when {
            rest == 0 -> Unit
            rest <= 10 -> parts += ones[rest]
            rest == 11 -> parts += "أحد عشر"
            rest == 12 -> parts += "اثني عشر"
            rest < 20 -> parts += "${ones[rest - 10]} عشر"
            else -> {
                if (rest % 10 > 0) parts += ones[rest % 10]
                parts += tens[rest / 10 - 2]
            }
        }
        return parts.joinToString(" و")
    }
}
