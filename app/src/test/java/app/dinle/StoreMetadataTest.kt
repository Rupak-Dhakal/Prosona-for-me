package app.dinle

import app.dinle.ui.ALL_LOCALES
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The store listings: complete in every UI language, inside the stores' limits, and free of claims the app dropped. */
class StoreMetadataTest {
    /** The unit-test working directory is app/. */
    private val root = File("../fastlane/metadata/android")
    private val listings: List<File> = root.listFiles().orEmpty().filter { it.isDirectory }.sorted()

    private fun text(listing: File, name: String): String = File(listing, name).readText().trimEnd('\n')

    @Test
    fun everyUiLanguageHasAListing() {
        assertEquals(ALL_LOCALES.map { it.substringBefore('-') }.sorted(), listings.map { it.name.substringBefore('-') }.sorted())
    }

    @Test
    fun listingsKeepTheStoreLimits() {
        listings.forEach { l ->
            mapOf("title.txt" to 30, "short_description.txt" to 80, "full_description.txt" to 4000).forEach { (name, limit) ->
                assertTrue("${l.name}/$name", text(l, name).length in 1..limit)
            }
            // The trailing newline counts here, as in scripts/release_prep.py.
            File(l, "changelogs").listFiles().orEmpty().forEach { assertTrue("$it", it.readText().length in 2..500) }
        }
    }

    @Test
    fun titlesCarryTheAppsName() {
        listings.forEach { l ->
            val title = text(l, "title.txt")
            assertTrue("${l.name}: $title", title == "Prosona" || title.startsWith("Prosona: "))
        }
    }

    /** v1.7.1 retired the Eco choice: Supertonic always reads and Piper only steps in, so no listing may offer a mode. */
    @Test
    fun noListingOffersAnEngineChoice() {
        val retired = Regex("""\bEco\b|\bEko\b|Power Saver|Piper VITS""", RegexOption.IGNORE_CASE)
        listings.forEach { l ->
            listOf("title.txt", "short_description.txt", "full_description.txt").forEach { name ->
                assertFalse("${l.name}/$name: ${retired.find(text(l, name))?.value}", retired.containsMatchIn(text(l, name)))
            }
        }
    }
}
