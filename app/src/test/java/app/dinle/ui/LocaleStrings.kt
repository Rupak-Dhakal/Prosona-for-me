package app.dinle.ui

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The shipped Spanish and German strings, so the fit budgets measure the real labels and cannot drift from them. */
internal val FITTED_LOCALES: List<String> = listOf("es", "de")

/** Every UI language the app ships, English (the default `values`) included. */
internal val ALL_LOCALES: List<String> = listOf("en", "tr") + FITTED_LOCALES

internal fun localeStrings(language: String): Map<String, String> {
    val folder = if (language == "en") "values" else "values-$language"
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
    val nodes = doc.documentElement.getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
}
