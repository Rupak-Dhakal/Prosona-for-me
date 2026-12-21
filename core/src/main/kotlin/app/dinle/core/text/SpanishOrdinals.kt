package app.dinle.core.text

/**
 * Spanish ordinal abbreviations spoken as words in `speakText` only: "1.º" → "primero", "3.ª" → "tercera",
 * "1.er" → "primer", "2.os" → "segundos". Display text and offsets are untouched, so this is not a
 * `TEXT_PIPELINE_VERSION` change. Numbers above 20 stay as written; the engine reads them.
 */
internal object SpanishOrdinals {
    // Masculine stems; the feminine and plural forms swap or add the final vowel.
    private val stems: List<String> = listOf(
        "primer", "segund", "tercer", "cuart", "quint", "sext", "séptim", "octav", "noven", "décim",
        "undécim", "duodécim", "decimotercer", "decimocuart", "decimoquint", "decimosext", "decimoséptim",
        "decimoctav", "decimonoven", "vigésim",
    )

    // "1.º", "1º", "1.ª", "1ª", "1.er", "1.os", "1.as": the letter forms need the dot, so "2a" or "3er" is left alone.
    private val pattern = Regex("(?<![\\p{L}\\p{N}.,])(\\d{1,2})(?:\\.?([ºª])|\\.(er|os|as))(?![\\p{L}\\p{N}])")

    fun normalize(text: String): String = pattern.replace(text) { m ->
        val n = m.groupValues[1].toInt()
        val stem = stems.getOrNull(n - 1) ?: return@replace m.value
        when (m.groupValues[2].ifEmpty { m.groupValues[3] }) {
            "º" -> stem + "o"
            "ª" -> stem + "a"
            "os" -> stem + "os"
            "as" -> stem + "as"
            // Only "primer" and "tercer" (and their compounds) have the shortened form.
            "er" -> if (stem.endsWith("primer") || stem.endsWith("tercer")) stem else m.value
            else -> m.value
        }
    }
}
