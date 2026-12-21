package app.dinle.ui.settings

import app.dinle.data.AppLanguage
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * One row of the app-language picker. [name] is the language's own name ("Türkçe"), or the "System default" label;
 * [localizedName] is what the current UI language calls it ("Turkish"), null when that adds nothing.
 */
data class LanguageChoice(val language: AppLanguage, val name: String, val localizedName: String?)

/**
 * The picker's rows for [query]: "System default", then the language in use, then the others by their own name. The two
 * pinned rows are searched like the rest, so a query shows matches only; a blank one shows everything.
 */
fun languageChoices(
    current: AppLanguage,
    query: String,
    uiLocale: Locale,
    nameOf: (AppLanguage) -> String,
): List<LanguageChoice> {
    // The root collation: "Čeština" sorts beside C, and the order is the same whatever the UI language is.
    val collator = Collator.getInstance(Locale.ROOT)
    val needle = foldForSearch(query)
    return AppLanguage.entries
        .map { language ->
            val name = nameOf(language)
            val localized = language.tag?.let { Locale.forLanguageTag(it).getDisplayLanguage(uiLocale) }
            LanguageChoice(language, name, localized?.takeUnless { it.isBlank() || foldForSearch(it) == foldForSearch(name) })
        }
        .sortedWith(compareBy<LanguageChoice> { pinRank(it.language, current) }.thenBy(collator) { it.name })
        .filter { it.matches(needle) }
}

private fun pinRank(language: AppLanguage, current: AppLanguage): Int = when (language) {
    AppLanguage.SYSTEM -> 0
    current -> 1
    else -> 2
}

private fun LanguageChoice.matches(needle: String): Boolean =
    needle.isEmpty() ||
        needle in foldForSearch(name) ||
        (localizedName != null && needle in foldForSearch(localizedName)) ||
        language.tag?.startsWith(needle) == true

private val combiningMarks = Regex("\\p{M}+")

/** Case, accents and the Turkish dotless ı do not matter to a search: "turkce" finds "Türkçe". Locale-invariant. */
private fun foldForSearch(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(combiningMarks, "").lowercase(Locale.ROOT).replace('ı', 'i')
