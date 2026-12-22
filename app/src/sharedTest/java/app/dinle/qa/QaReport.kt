package app.dinle.qa

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import java.io.File

/**
 * Collects every check of one test class, so a run reports all failures and not only the first, and writes one TSV per
 * class for `scripts/release_qa_sweep.py`. A picture is kept only for a surface that failed.
 */
internal class QaReport(private val name: String) {
    private val rows = ArrayList<String>()
    private val failures = ArrayList<String>()

    fun record(lang: String, scale: String, surface: String, findings: List<String>, root: SemanticsNodeInteraction? = null) {
        val shot = if (findings.isNotEmpty() && root != null) capture("$name-$lang-$scale-$surface", root) else ""
        if (findings.isEmpty()) {
            rows += row(lang, scale, surface, "PASS", "", "")
        }
        findings.distinct().forEach {
            rows += row(lang, scale, surface, "FAIL", it, shot)
            failures += "$lang ${scale}x $surface: $it"
        }
    }

    fun skipped(lang: String, surface: String, why: String) {
        rows += row(lang, "1.0", surface, "SKIP", why, "")
    }

    fun finish() {
        File(QaDevice.outputDir, "$name.tsv").writeText(rows.joinToString("\n", postfix = "\n"))
        if (failures.isNotEmpty()) {
            throw AssertionError("${failures.size} findings in $name:\n" + failures.joinToString("\n"))
        }
    }

    private fun row(vararg cells: String): String = (listOf(QaDevice.HOST, name) + cells).joinToString("\t") {
        it.replace(Regex("[\\t\\r\\n]+"), " ")
    }

    private fun capture(file: String, root: SemanticsNodeInteraction): String = try {
        val target = File(QaDevice.outputDir, "$file.png")
        target.outputStream().use { root.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
        target.name
    } catch (e: Throwable) {
        // A window that cannot be drawn must not hide the finding itself.
        ""
    }
}
