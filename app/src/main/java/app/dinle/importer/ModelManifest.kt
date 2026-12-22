package app.dinle.importer

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import java.io.File

/** Why a model was not installed. Typed so the UI can word each case in the UI language (D11, `RejectionText`). */
sealed interface Rejection {
    data class MissingFiles(val names: List<String>) : Rejection
    data class EmptyFiles(val names: List<String>) : Rejection
    data class MultipleOnnx(val names: List<String>) : Rejection
    data object UnknownLanguage : Rejection
    data object Unrecognized : Rejection

    // Import-level cases (ModelImporter), not found by ModelManifest.detect.
    data object CannotOpen : Rejection
    data object NotAnArchive : Rejection
    data object Unreadable : Rejection
    data class AlreadyInstalled(val id: String) : Rejection
    data object CannotMove : Rejection

    /**
     * English diagnostic for logs and exception details only (EngineManager's load check). It is never shown in the
     * UI, which words every case through `RejectionText` in the UI language.
     */
    fun message(): String = when (this) {
        is MissingFiles -> "Missing model files: ${names.joinToString()}"
        is EmptyFiles -> "Empty model files: ${names.joinToString()}"
        is MultipleOnnx -> "A Piper voice must contain exactly one .onnx file, found: ${names.joinToString()}"
        UnknownLanguage -> "Only these Piper voices are supported: ${ModelManifest.supportedPiperVoices()}."
        Unrecognized -> "This is not a Supertonic 3 or Piper (sherpa-onnx) TTS model."
        CannotOpen -> "Cannot open the file."
        NotAnArchive -> "Not a .tar.bz2 or .zip archive."
        Unreadable -> "Could not read the model."
        is AlreadyInstalled -> "“$id” is already installed."
        CannotMove -> "Could not move the model into place."
    }
}

sealed interface ManifestResult {
    data class Valid(val manifest: ModelManifest) : ManifestResult
    data class Rejected(val reason: Rejection) : ManifestResult
}

/**
 * The files a model needs, found by what is present (PLAN Phase 3). Detection doubles as pre-validation:
 * EngineManager re-runs it before every native construction, so sherpa never sees a missing or empty path.
 */
sealed interface ModelManifest {
    val dir: File
    val kind: EngineKind
    val languages: Set<BookLanguage>
    val requiredFiles: List<File>

    data class Quality(
        override val dir: File,
        val durationPredictor: File,
        val textEncoder: File,
        val vectorEstimator: File,
        val vocoder: File,
        val ttsJson: File,
        val unicodeIndexer: File,
        val voiceBin: File,
    ) : ModelManifest {
        override val kind: EngineKind get() = EngineKind.QUALITY
        override val languages: Set<BookLanguage> get() = QUALITY_LANGUAGES
        override val requiredFiles: List<File>
            get() = listOf(durationPredictor, textEncoder, vectorEstimator, vocoder, ttsJson, unicodeIndexer, voiceBin)
    }

    data class Eco(
        override val dir: File,
        val model: File,
        val tokens: File,
        val espeakData: File,
        val language: BookLanguage,
        /** The voice was trained on plain letters, not on espeak's phonemes (`PiperLetters`). */
        val readsLetters: Boolean = false,
    ) : ModelManifest {
        override val kind: EngineKind get() = EngineKind.ECO
        override val languages: Set<BookLanguage> get() = setOf(language)
        override val requiredFiles: List<File> get() = listOf(model, tokens)
    }

    companion object {
        /** The book languages Supertonic 3 reads: one model file set for all, so it is a fact of the app, not of a pack. */
        val QUALITY_LANGUAGES: Set<BookLanguage> =
            BookLanguage.entries.filterTo(LinkedHashSet()) { LanguageProfile.of(it).readBySupertonic }

        private val QUALITY_ONNX = listOf("duration_predictor", "text_encoder", "vector_estimator", "vocoder")
        private val QUALITY_FIXED = listOf("tts.json", "unicode_indexer.bin", "voice.bin")
        private const val ESPEAK_DIR = "espeak-ng-data"

        /** Every book language but those Piper has no voice for (Croatian): only the main voice reads them. */
        private val PIPER_LANGUAGES: List<BookLanguage> = BookLanguage.entries.filter { LanguageProfile.of(it).hasPiperVoices }

        private val LOCALE = piperLocaleRegex(PIPER_LANGUAGES.map { it.tag })

        /**
         * Finds the language of a Piper voice in its name, for the languages in [tags] only:
         * "tr_TR-fettah-medium.onnx" or "vits-piper-en_US-amy-low", a locale at the start or after '-'.
         */
        internal fun piperLocaleRegex(tags: List<String>): Regex =
            Regex("(?:^|-)(${tags.joinToString("|", transform = Regex::escape)})_[A-Za-z]{2}(?:$|[-.])")

        /** "English, Türkçe, …": every language with Piper voices, for the unknown-language rejection (a snackbar). */
        fun supportedPiperVoices(): String =
            PIPER_LANGUAGES.joinToString(", ") { LanguageProfile.of(it).endonym }

        fun detect(dir: File): ManifestResult {
            val root = unwrap(dir)
            val files = root.listFiles().orEmpty().filter { it.isFile }
            val names = files.map { it.name }
            val looksQuality = QUALITY_ONNX.any { prefix -> names.any { it.startsWith(prefix) && it.endsWith(".onnx") } } ||
                "unicode_indexer.bin" in names
            return when {
                looksQuality -> detectQuality(root, files)
                names.any { it.endsWith(".onnx") } || "tokens.txt" in names -> detectEco(root, files)
                else -> ManifestResult.Rejected(Rejection.Unrecognized)
            }
        }

        /** Archives usually wrap everything in one top-level directory; look inside it. */
        private fun unwrap(dir: File): File {
            var current = dir
            while (true) {
                val children = current.listFiles().orEmpty()
                val only = children.singleOrNull() ?: return current
                if (!only.isDirectory) return current
                current = only
            }
        }

        private fun detectQuality(root: File, files: List<File>): ManifestResult {
            val missing = mutableListOf<String>()
            val onnx = QUALITY_ONNX.map { prefix ->
                files.firstOrNull { it.name.startsWith(prefix) && it.name.endsWith(".onnx") }
                    .also { if (it == null) missing += "$prefix*.onnx" }
            }
            val fixed = QUALITY_FIXED.map { name ->
                files.firstOrNull { it.name == name }.also { if (it == null) missing += name }
            }
            if (missing.isNotEmpty()) return ManifestResult.Rejected(Rejection.MissingFiles(missing))
            val m = Quality(
                dir = root,
                durationPredictor = onnx[0]!!, textEncoder = onnx[1]!!, vectorEstimator = onnx[2]!!, vocoder = onnx[3]!!,
                ttsJson = fixed[0]!!, unicodeIndexer = fixed[1]!!, voiceBin = fixed[2]!!,
            )
            return checkNonEmpty(m)
        }

        private fun detectEco(root: File, files: List<File>): ManifestResult {
            val onnx = files.filter { it.name.endsWith(".onnx") }
            if (onnx.size > 1) return ManifestResult.Rejected(Rejection.MultipleOnnx(onnx.map { it.name }.sorted()))
            val tokens = files.firstOrNull { it.name == "tokens.txt" }
            val espeak = File(root, ESPEAK_DIR)
            val missing = buildList {
                if (onnx.isEmpty()) add("*.onnx")
                if (tokens == null) add("tokens.txt")
                if (!espeak.isDirectory || espeak.listFiles().isNullOrEmpty()) add("$ESPEAK_DIR/")
            }
            if (missing.isNotEmpty()) return ManifestResult.Rejected(Rejection.MissingFiles(missing))
            val model = onnx.single()
            val language = languageOf(model.name) ?: languageOf(root.name)
                ?: return ManifestResult.Rejected(Rejection.UnknownLanguage)
            return checkNonEmpty(Eco(root, model, tokens!!, espeak, language, readsLetters(model)))
        }

        /**
         * Piper's own description beside the model says what the voice was trained on. The .onnx metadata does not: it
         * claims espeak for every voice. Older voices leave the field out, and all of those read phonemes.
         */
        private fun readsLetters(model: File): Boolean {
            val config = File(model.parentFile, model.name + ".json")
            return config.isFile && config.length() < MAX_CONFIG_BYTES && LETTERS.containsMatchIn(config.readText())
        }

        private const val MAX_CONFIG_BYTES = 1_000_000L
        private val LETTERS = Regex("\"phoneme_type\"\\s*:\\s*\"text\"")

        private fun languageOf(name: String): BookLanguage? =
            LOCALE.find(name.removePrefix("vits-piper-"))?.groupValues?.get(1)?.let(BookLanguage::fromTag)

        private fun checkNonEmpty(m: ModelManifest): ManifestResult {
            val empty = m.requiredFiles.filter { it.length() == 0L }.map { it.name }
            return if (empty.isEmpty()) ManifestResult.Valid(m) else ManifestResult.Rejected(Rejection.EmptyFiles(empty))
        }
    }
}
