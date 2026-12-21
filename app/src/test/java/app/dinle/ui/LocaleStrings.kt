package app.dinle.ui

import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** The unit-test working directory is app/. */
private val RES = File("src/main/res")

/**
 * Every UI language the app ships by its BCP 47 tag, English first, each with its resource folder. Found on disk, so a
 * new `values-*` translation is checked the moment it is added.
 */
internal val LOCALE_FOLDERS: Map<String, String> =
    mapOf("en" to "values") +
        RES.list().orEmpty().sorted().filter { it.startsWith("values-") && File(RES, "$it/strings.xml").isFile }.associateBy(::localeTag)

internal val ALL_LOCALES: List<String> = LOCALE_FOLDERS.keys.toList()

/** The shipped translations the fit budgets measure. Turkish has budgets of its own, pinned with English in each test. */
internal val FITTED_LOCALES: List<String> = ALL_LOCALES - setOf("en", "tr")

/** "values-in" → "id", "values-pt-rBR" → "pt-BR", "values-b+sr+Latn" → "sr-Latn". */
internal fun localeTag(folder: String): String {
    val qualifier = folder.removePrefix("values-")
    val tag = if (qualifier.startsWith("b+")) qualifier.removePrefix("b+").replace('+', '-') else qualifier.replace("-r", "-")
    val language = tag.substringBefore('-')
    // Android keeps the old ISO 639 codes in folder names; the app, like BCP 47, uses the current ones.
    val current = mapOf("in" to "id", "iw" to "he", "ji" to "yi")[language] ?: language
    return Locale.forLanguageTag(current + tag.removePrefix(language)).toLanguageTag()
}

internal fun stringsFile(language: String): File = File(RES, "${LOCALE_FOLDERS.getValue(language)}/strings.xml")

internal fun localeStrings(language: String): Map<String, String> {
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(stringsFile(language))
    val nodes = doc.documentElement.getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
}
