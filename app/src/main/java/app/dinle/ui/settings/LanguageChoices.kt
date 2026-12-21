package app.dinle.ui.settings

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.data.AppLanguage
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** A language a picker offers. [name] is its own name ("Türkçe"); a null [tag] is "System default", with that label. */
data class LanguageOption<T>(val language: T, val tag: String?, val name: String)

/** The UI languages, "System default" ([systemName]) included. */
fun appLanguageOptions(systemName: String): List<LanguageOption<AppLanguage>> =
    AppLanguage.entries.map { LanguageOption(it, it.tag, it.endonym ?: systemName) }

/** The languages a book can be read in, whether or not the UI is translated into them. */
val bookLanguageOptions: List<LanguageOption<BookLanguage>> =
    BookLanguage.entries.map { LanguageOption(it, it.tag, LanguageProfile.of(it).endonym) }

/**
 * One row of a language picker: an option, and in [localizedName] what the current UI language calls it ("Turkish"),
 * null when that adds nothing.
 */
data class LanguageChoice<T>(val option: LanguageOption<T>, val localizedName: String?) {
    val language: T get() = option.language
    val name: String get() = option.name
}

/**
 * The picker's rows for [query]: "System default", then the language in use, then the others by their own name. The two
 * pinned rows are searched like the rest, so a query shows matches only; a blank one shows everything.
 */
fun <T> languageChoices(
    options: List<LanguageOption<T>>,
    current: T,
    query: String,
    uiLocale: Locale,
): List<LanguageChoice<T>> {
    // The root collation: "Čeština" sorts beside C, and the order is the same whatever the UI language is.
    val collator = Collator.getInstance(Locale.ROOT)
    val needle = foldForSearch(query)
    return options
        .map { option ->
            val localized = option.tag?.let { Locale.forLanguageTag(it).getDisplayLanguage(uiLocale) }
            LanguageChoice(option, localized?.takeUnless { it.isBlank() || foldForSearch(it) == foldForSearch(option.name) })
        }
        .sortedWith(compareBy<LanguageChoice<T>> { pinRank(it.option, current) }.thenBy(collator) { it.name })
        .filter { it.matches(needle) }
}

private fun <T> pinRank(option: LanguageOption<T>, current: T): Int = when {
    option.tag == null -> 0
    option.language == current -> 1
    else -> 2
}

private fun LanguageChoice<*>.matches(needle: String): Boolean =
    needle.isEmpty() ||
        needle in foldForSearch(name) ||
        (localizedName != null && needle in foldForSearch(localizedName)) ||
        option.tag?.startsWith(needle) == true

private val combiningMarks = Regex("\\p{M}+")

/** Case, accents and the Turkish dotless ı do not matter to a search: "turkce" finds "Türkçe". Locale-invariant. */
private fun foldForSearch(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(combiningMarks, "").lowercase(Locale.ROOT).replace('ı', 'i')
