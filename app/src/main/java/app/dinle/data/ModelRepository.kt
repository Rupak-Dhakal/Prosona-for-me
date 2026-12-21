package app.dinle.data

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.db.InstalledModelEntity
import app.dinle.data.db.ModelDao
import app.dinle.importer.ModelManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

data class InstalledModel(
    val id: String,
    val kind: EngineKind,
    val displayName: String,
    val dirPath: String,
    val languages: Set<BookLanguage>,
    val sizeBytes: Long,
    val sampleRate: Int,
    val voiceCount: Int,
    val licenseName: String,
    val installedAt: Long,
)

/** Room rows for installed models; the files themselves are owned by ModelImporter. */
class ModelRepository(private val dao: ModelDao) {
    fun observeModels(): Flow<List<InstalledModel>> = dao.observeAll().map { rows -> rows.mapNotNull { it.toModel() } }

    suspend fun get(id: String): InstalledModel? = dao.get(id)?.toModel()

    suspend fun add(model: InstalledModel) {
        dao.upsert(model.toEntity())
    }

    /**
     * Import stores 0 speakers ("known only once loaded"); the first load records the real number, so the voice
     * pickers in Settings and the reader can offer Voice 0..N-1 (Supertonic 3 has 10).
     */
    suspend fun recordVoiceCount(id: String, voiceCount: Int) {
        dao.updateVoiceCount(id, voiceCount)
    }

    suspend fun delete(model: InstalledModel) {
        dao.delete(model.id)
        withContext(Dispatchers.IO) { File(model.dirPath).deleteRecursively() }
    }
}

private fun InstalledModelEntity.toModel(): InstalledModel? {
    val engineKind = EngineKind.entries.firstOrNull { it.name == kind } ?: return null
    return InstalledModel(
        id = id,
        kind = engineKind,
        displayName = displayName,
        dirPath = dirPath,
        // The CSV is a snapshot from import time: a Supertonic 3 pack installed before v1.8.0 says "en,tr" although the
        // same files read every other book language too. Its languages come from the app instead, so no re-import is needed.
        languages = when (engineKind) {
            EngineKind.QUALITY -> ModelManifest.QUALITY_LANGUAGES
            EngineKind.ECO -> languagesCsv.split(',').mapNotNull { BookLanguage.fromTag(it) }.toSet()
        },
        sizeBytes = sizeBytes,
        sampleRate = sampleRate,
        voiceCount = voiceCount,
        licenseName = licenseName,
        installedAt = installedAt,
    )
}

private fun InstalledModel.toEntity(): InstalledModelEntity = InstalledModelEntity(
    id = id,
    kind = kind.name,
    displayName = displayName,
    dirPath = dirPath,
    languagesCsv = languages.sortedBy { it.ordinal }.joinToString(",") { it.tag },
    sizeBytes = sizeBytes,
    sampleRate = sampleRate,
    voiceCount = voiceCount,
    licenseName = licenseName,
    installedAt = installedAt,
)
