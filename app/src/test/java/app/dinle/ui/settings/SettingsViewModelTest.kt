package app.dinle.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.dinle.core.tts.EngineKind
import app.dinle.data.GovernorMode
import app.dinle.data.ModelRepository
import app.dinle.data.SettingsRepository
import app.dinle.data.db.InstalledModelEntity
import app.dinle.data.db.ModelDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** v1.7.1 Settings: the engine controls are retired, and the default speed saves once and reaches playback once. */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private object NoModels : ModelDao {
        override fun observeAll(): Flow<List<InstalledModelEntity>> = flowOf(emptyList())
        override suspend fun get(id: String): InstalledModelEntity? = null
        override suspend fun upsert(model: InstalledModelEntity) = Unit
        override suspend fun delete(id: String) = Unit
        override suspend fun updateVoiceCount(id: String, voiceCount: Int) = Unit
    }

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun withRepository(block: suspend (SettingsRepository, DataStore<Preferences>) -> Unit) =
        runBlocking {
            val job = SupervisorJob()
            val file = File(tmp.root, "settings.preferences_pb")
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            try {
                withTimeout(10_000) { block(SettingsRepository(store), store) }
            } finally {
                job.cancelAndJoin()
            }
        }

    /** No Standard | Power Saver row, no Auto-Eco switch, no Save-battery switch: nothing left to call. */
    @Test fun theRetiredEngineSettersAreGone() {
        val names = SettingsViewModel::class.java.methods.map { it.name }.toSet()
        listOf("setEngine", "setAutoEco", "setSaveBattery").forEach { assertTrue(it, it !in names) }
    }

    @Test fun theDefaultSpeedIsSavedAndReachesPlaybackOnce() = withRepository { repository, _ ->
        val heard = mutableListOf<Float>()
        val vm = SettingsViewModel(repository, ModelRepository(NoModels), onSpeedChanged = { heard += it })
        vm.setSpeed(1.3f)
        assertEquals(1.3f, repository.settings.first { it.speed == 1.3f }.speed)
        while (heard.isEmpty()) delay(10)
        assertEquals(listOf(1.3f), heard)
    }

    /** A v1.7.0 Power Saver user opening Settings sees the main voice and the safety net, with nothing written. */
    @Test fun aLegacyPowerSaverStoreShowsTheAutomaticSafetyNet() = withRepository { repository, store ->
        store.edit {
            it[stringPreferencesKey("engine")] = "ECO"
            it[stringPreferencesKey("governor_mode")] = "ADAPTIVE"
        }
        val vm = SettingsViewModel(repository, ModelRepository(NoModels))
        val shown = vm.state.first { it.settings.speed > 0f && it.slots.isNotEmpty() }.settings
        assertEquals(EngineKind.QUALITY, shown.engine)
        assertEquals(GovernorMode.PREFER_QUALITY, shown.governorMode)
        assertTrue(shown.autoEco)
        assertEquals("ECO", store.data.first()[stringPreferencesKey("engine")])
    }
}
