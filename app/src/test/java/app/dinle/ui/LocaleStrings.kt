package app.dinle.ui

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The shipped Spanish and German strings, so the fit budgets measure the real labels and cannot drift from them. */
internal val FITTED_LOCALES: List<String> = listOf("es", "de")

internal fun localeStrings(language: String): Map<String, String> {
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/values-$language/strings.xml"))
    val nodes = doc.documentElement.getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.associate { it.getAttribute("name") to it.textContent }
}
