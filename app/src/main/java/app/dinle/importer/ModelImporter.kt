package app.dinle.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import app.dinle.core.tts.EngineKind
import app.dinle.data.InstalledModel
import app.dinle.data.ModelRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

sealed interface ModelImportResult {
    /** [licenseText] is shown to the user before the model is used (PLAN Phase 3). */
    data class Imported(val model: InstalledModel, val licenseText: String) : ModelImportResult
    data class Rejected(val reason: Rejection) : ModelImportResult
}

/**
 * SAF archive or folder → `models/.staging-<uuid>` → validate → atomic rename to `models/<id>` → Room (PLAN §3.4).
 * Native code needs real paths, so models always end up as plain files under filesDir.
 */
class ModelImporter(
    private val contentResolver: ContentResolver,
    private val modelsDir: File,
    private val models: ModelRepository,
) {
    suspend fun importArchive(uri: Uri): ModelImportResult = withStaging { staging ->
        val input = contentResolver.openInputStream(uri) ?: return@withStaging ModelImportResult.Rejected(Rejection.CannotOpen)
        input.use { ArchiveExtractor.extract(it, staging) }
        install(staging)
    }

    suspend fun importFolder(treeUri: Uri): ModelImportResult = withStaging { staging ->
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val name = displayName(DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)) ?: "model"
        copyTree(treeUri, rootId, File(staging, safeName(name)))
        install(staging)
    }

    /** A crash mid-import leaves a staging directory behind; clear them on app start (PLAN §3.4). */
    suspend fun cleanStaging() = withContext(Dispatchers.IO) {
        modelsDir.listFiles().orEmpty().filter { it.name.startsWith(STAGING_PREFIX) }.forEach { it.deleteRecursively() }
    }

    private suspend fun withStaging(block: suspend (File) -> ModelImportResult): ModelImportResult =
        withContext(Dispatchers.IO) {
            modelsDir.mkdirs()
            val staging = File(modelsDir, "$STAGING_PREFIX${UUID.randomUUID()}").apply { mkdirs() }
            try {
                block(staging)
            } catch (_: UnsupportedArchiveException) {
                ModelImportResult.Rejected(Rejection.NotAnArchive)
            } catch (e: IOException) {
                // Includes "Archive entry escapes the destination": still rejected, the detail only goes to the log.
                Log.w(TAG, "Model import failed: ${e.message}")
                ModelImportResult.Rejected(Rejection.Unreadable)
            } finally {
                staging.deleteRecursively()
            }
        }

    private suspend fun install(staging: File): ModelImportResult {
        val manifest = when (val r = ModelManifest.detect(staging)) {
            is ManifestResult.Valid -> r.manifest
            is ManifestResult.Rejected -> return ModelImportResult.Rejected(r.reason)
        }
        val id = modelId(manifest, staging)
        val target = File(modelsDir, id)
        if (target.exists()) return ModelImportResult.Rejected(Rejection.AlreadyInstalled(id))
        // Same filesystem, so this is an atomic move: a model directory is either complete or absent.
        if (!manifest.dir.renameTo(target)) return ModelImportResult.Rejected(Rejection.CannotMove)

        val modelCard = File(target, MODEL_CARD).takeIf { it.isFile }?.readText()?.take(MAX_LICENSE_CHARS)
        val model = InstalledModel(
            id = id,
            kind = manifest.kind,
            displayName = id,
            dirPath = target.path,
            languages = manifest.languages,
            sizeBytes = target.walkTopDown().filter { it.isFile }.sumOf { it.length() },
            // Nominal rates (PLAN §1.3); the loaded engine reports the real one.
            sampleRate = if (manifest.kind == EngineKind.QUALITY) 44_100 else 22_050,
            voiceCount = 0, // known only once loaded
            licenseName = licenseName(manifest.kind, modelCard),
            installedAt = System.currentTimeMillis(),
        )
        try {
            models.add(model)
        } catch (e: Exception) {
            target.deleteRecursively()
            throw IOException("Could not save the model: ${e.message}", e)
        }
        val license = if (manifest.kind == EngineKind.QUALITY) OPENRAIL_NOTICE else modelCard ?: NO_MODEL_CARD
        return ModelImportResult.Imported(model, license)
    }

    private fun modelId(manifest: ModelManifest, staging: File): String {
        if (manifest.dir != staging) return safeName(manifest.dir.name)
        val base = when (manifest.kind) {
            EngineKind.QUALITY -> "supertonic"
            EngineKind.ECO -> "piper-${manifest.languages.single().tag}"
        }
        return "$base-${System.currentTimeMillis()}"
    }

    private fun copyTree(treeUri: Uri, docId: String, dest: File) {
        dest.mkdirs()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        contentResolver.query(children, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val childId = c.getString(0)
                val target = File(dest, safeName(c.getString(1) ?: continue))
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    copyTree(treeUri, childId, target)
                } else {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val input = contentResolver.openInputStream(uri) ?: throw IOException("Cannot read ${target.name}")
                    input.use { i -> target.outputStream().use { i.copyTo(it) } }
                }
            }
        } ?: throw IOException("Cannot list the folder.")
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun licenseName(kind: EngineKind, modelCard: String?): String = when (kind) {
        EngineKind.QUALITY -> "BigScience OpenRAIL-M"
        EngineKind.ECO -> modelCard?.lineSequence()
            ?.firstOrNull { it.contains("licen", ignoreCase = true) }
            ?.trim()?.trimStart('#', '*', '-', ' ')?.take(80)
            ?: "Unknown (no MODEL_CARD)"
    }

    companion object {
        const val STAGING_PREFIX: String = ".staging-"
        private const val TAG = "ModelImporter"
        private const val MODEL_CARD = "MODEL_CARD"
        private const val MAX_LICENSE_CHARS = 8_000

        /** A directory or file name that cannot escape its parent or collide with staging/hidden entries. */
        fun safeName(name: String): String =
            name.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.').ifEmpty { "model" }

        private const val NO_MODEL_CARD =
            "This voice has no MODEL_CARD. Check its dataset licence before relying on it (PLAN §1.3)."

        private const val OPENRAIL_NOTICE = """Supertonic 3 weights are licensed under the BigScience OpenRAIL-M licence.

By using this model you agree to its use restrictions, including:
• Do not use it to impersonate a real person or to deceive.
• Disclose that the audio is machine-generated where that matters.
• Use it only lawfully and not for the uses the licence forbids.

Supertone Inc. has dissolved and the upstream project is archived: keep your own backup of the model archive.
The sherpa-onnx runtime is Apache-2.0; Prosona itself is GPL-3.0-or-later."""
    }
}
