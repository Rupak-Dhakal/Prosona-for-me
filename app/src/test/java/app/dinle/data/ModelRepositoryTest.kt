package app.dinle.data

import app.dinle.core.model.BookLanguage
import app.dinle.data.db.InstalledModelEntity
import app.dinle.data.db.ModelDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.8.0: a pack installed by an older version, whose Room row still says "en,tr". */
class ModelRepositoryTest {
    private class Rows(private val rows: List<InstalledModelEntity>) : ModelDao {
        override fun observeAll(): Flow<List<InstalledModelEntity>> = flowOf(rows)
        override suspend fun get(id: String): InstalledModelEntity? = rows.firstOrNull { it.id == id }
        override suspend fun upsert(model: InstalledModelEntity) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun updateVoiceCount(id: String, voiceCount: Int) = Unit
    }

    private fun row(id: String, kind: String, languages: String) = InstalledModelEntity(
        id = id, kind = kind, displayName = id, dirPath = "/$id", languagesCsv = languages,
        sizeBytes = 1, sampleRate = 44_100, voiceCount = 10, licenseName = "L", installedAt = 1,
    )

    private val repository = ModelRepository(Rows(listOf(row("q", "QUALITY", "en,tr"), row("e", "ECO", "tr"))))

    @Test fun anInstalledSupertonicPackReadsSpanishAndGermanWithoutAReimport() = runTest {
        assertEquals(BookLanguage.entries.toSet(), repository.get("q")!!.languages)
        assertEquals(BookLanguage.entries.toSet(), repository.observeModels().first().first { it.id == "q" }.languages)
    }

    @Test fun aPiperPackKeepsItsOneLanguage() = runTest {
        assertEquals(setOf(BookLanguage.TR), repository.get("e")!!.languages)
    }
}
