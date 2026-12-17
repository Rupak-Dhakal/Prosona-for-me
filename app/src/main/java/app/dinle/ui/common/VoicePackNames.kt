package app.dinle.ui.common

import app.dinle.core.tts.EngineKind
import app.dinle.data.InstalledModel
import java.util.Locale

/**
 * v1.7.1: what an installed voice pack is called outside Manage voice packs. An [InstalledModel.displayName] is its
 * directory id ("sherpa-onnx-supertonic-3-tts-int8-…", "vits-piper-en_US-lessac-medium"), which only that screen shows,
 * where download, storage and licences are inspected. Everywhere else a pack is named by its speaker when the id
 * carries one, else by a plain fallback; duplicates are numbered so a picker never offers two identical rows.
 */
object VoicePackNames {
    // "…en_US-lessac-medium" or "tr_TR-fettah_x-low": a locale, the speaker, then Piper's quality tier.
    private val PIPER_SPEAKER = Regex("(?:^|-)[a-z]{2,3}_[A-Z]{2}-(.+?)-(?:x_low|low|medium|high)$")

    /** "vits-piper-en_GB-northern_english_male-medium" → "Northern English Male"; null when the id names no speaker. */
    fun speakerName(model: InstalledModel): String? {
        if (model.kind != EngineKind.ECO) return null
        val raw = PIPER_SPEAKER.find(model.id)?.groupValues?.get(1) ?: return null
        val words = raw.split('_', '-').filter { it.isNotBlank() }
        if (words.isEmpty()) return null
        // Locale.ROOT: a Turkish default locale must not dot the I of "Ian".
        return words.joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(Locale.ROOT) } }
    }

    /** Model id → label for [models], each its speaker name or [fallback], numbered (oldest first) when repeated. */
    fun labels(models: List<InstalledModel>, fallback: String): Map<String, String> {
        val base = models.associate { it.id to (speakerName(it) ?: fallback) }
        val counts = base.values.groupingBy { it }.eachCount()
        val seen = mutableMapOf<String, Int>()
        return models.sortedWith(compareBy<InstalledModel> { it.installedAt }.thenBy { it.id }).associate { model ->
            val name = base.getValue(model.id)
            if (counts.getValue(name) == 1) {
                model.id to name
            } else {
                val n = seen.merge(name, 1, Int::plus) ?: 1
                model.id to String.format(Locale.ROOT, "%s %d", name, n)
            }
        }
    }
}
