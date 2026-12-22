package app.dinle.core.text

/**
 * Whole numbers in the words of one language, from a compact rule list: `base:text`, or `base/divisor:text`, separated
 * by `;`. The rule with the highest base that fits is used; the divisor is otherwise the power of ten in the base.
 *
 * In a rule's text `<<` is the quotient in words and `>>` the remainder; `[…]` is left out when the remainder is zero,
 * and `[a|b]` then says b. `{one|few|many}` is a noun counted by the quotient ([plural] picks the form).
 *
 * [variants] are the exceptions of one position ("due" but "ventitré", "два" but "две тысячи"): `from..to:text` or
 * `n:text`, asked for as `<x<` and `>x>`; `==` is the same number without the variant. A remainder keeps the variant.
 * `&` is the Portuguese "and" of a thousand. [BEFORE_NOUN] is the one used in front of a counted noun ("un", "ein", "két").
 */
internal class NumberWords(
    rules: String,
    variants: Map<Char, String> = emptyMap(),
    private val plural: (Long) -> Int = { 0 },
) {
    private class Rule(val from: Long, val to: Long, val divisor: Long, val text: String)

    private val main: List<Rule> = parse(rules, exact = false).sortedByDescending { it.from }
    private val exceptions: Map<Char, List<Rule>> = variants.mapValues { (_, list) -> parse(list, exact = true) }

    fun cardinal(n: Long, beforeNoun: Boolean = false): String {
        require(n in 0..MAX) { "out of range: $n" }
        return say(n, if (beforeNoun && BEFORE_NOUN in exceptions) BEFORE_NOUN else MAIN)
    }

    private fun say(n: Long, variant: Char): String {
        val rule = exceptions[variant]?.firstOrNull { n in it.from..it.to } ?: main.first { it.from <= n }
        val quotient = n / rule.divisor
        val rest = n % rule.divisor
        val chosen = optional.replace(rule.text) { m ->
            val (some, none) = m.groupValues[1].split('|').let { it[0] to it.getOrElse(1) { "" } }
            if (rest == 0L) none else some
        }
        return token.replace(chosen) { m ->
            val (left, right, forms) = m.destructured
            when {
                left.isNotEmpty() -> say(quotient, left[1].takeIf { it != '<' } ?: MAIN)
                right.isNotEmpty() -> say(rest, right[1].takeIf { it != '>' } ?: variant)
                forms.isNotEmpty() -> forms.split('|')[plural(quotient)]
                // Portuguese: "mil e cem", "mil cento e um"
                m.value == "&" -> if (rest < 100 || (rest < 1000 && rest % 100 == 0L)) " e " else " "
                else -> say(n, MAIN)
            }
        }
    }

    private fun parse(list: String, exact: Boolean): List<Rule> = list.split(';').map { entry ->
        val (head, text) = entry.split(':', limit = 2)
        val range = head.substringBefore('/').split("..")
        val from = range[0].toLong()
        val to = range.getOrNull(1)?.toLong() ?: if (exact) from else MAX
        val divisor = head.substringAfter('/', "").ifEmpty { null }?.toLong() ?: powerOfTen(from)
        Rule(from, to, divisor, text)
    }

    private fun powerOfTen(n: Long): Long {
        var power = 1L
        while (power * 10 <= n) power *= 10
        return if (power == 1L) 10L else power
    }

    companion object {
        /** Twelve digits; anything longer is a code or a phone number. */
        const val MAX: Long = 999_999_999_999L
        const val BEFORE_NOUN: Char = 'n'
        private const val MAIN = ' '
        private val optional = Regex("\\[([^\\]]*)\\]")
        private val token = Regex("(<[a-z]?<)|(>[a-z]?>)|\\{([^}]*)\\}|&|==")

        /** `"zero one two"` → `0:zero;1:one;2:two`, counting from [first]. */
        fun list(words: String, first: Int = 0): String =
            words.split(' ').withIndex().joinToString(";") { (i, word) -> "${first + i}:$word" }

        /** The same for the tens, 20 to 90, or hundreds: each word with [tail] behind it. */
        fun steps(words: String, step: Int, first: Int, tail: String): String =
            words.split(' ').withIndex().joinToString(";") { (i, word) -> "${(first + i) * step}:${word.replace('_', ' ')}$tail" }

        val ONE_OTHER: (Long) -> Int = { if (it == 1L) 0 else 1 }

        /** 2 to 4 thousand, 22 to 24 thousand: Ukrainian, Russian, Croatian. */
        val EAST_SLAVIC: (Long) -> Int = { if (it % 10 == 1L && it % 100 != 11L) 0 else if (isFew(it)) 1 else 2 }
        val POLISH: (Long) -> Int = { if (it == 1L) 0 else if (isFew(it)) 1 else 2 }
        val CZECH: (Long) -> Int = { if (it == 1L) 0 else if (it in 2..4) 1 else 2 }

        /** "două mii", "douăzeci de mii". */
        val ROMANIAN: (Long) -> Int = { if (it == 1L) 0 else if (it % 100 in 1..19) 1 else 2 }

        private fun isFew(n: Long): Boolean = n % 10 in 2..4 && n % 100 !in 12..14
    }
}
