package app.dinle.ui.models

import android.net.Uri
import android.os.Debug
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.dinle.core.model.BookLanguage
import app.dinle.core.text.SpeechNormalizer
import app.dinle.core.text.TextCleaner
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import app.dinle.data.InstalledModel
import app.dinle.data.ModelRepository
import app.dinle.importer.ModelImportResult
import app.dinle.importer.ModelImporter
import app.dinle.importer.Rejection
import app.dinle.tts.EngineLoadException
import app.dinle.tts.EngineManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LicenseNotice(val modelName: String, val text: String)

/** Debug Voice Test panel state (PLAN Phase 3). Times are wall-clock ms; RTF = synth time ÷ audio time. */
data class VoiceTestState(
    val text: String = SAMPLE_EN,
    val language: BookLanguage = BookLanguage.EN,
    val modelId: String? = null,
    val voiceId: Int = 0,
    val voiceCount: Int = 0,
    val busy: Boolean = false,
    val loadedProfile: EngineProfile? = null,
    val loadMs: Long? = null,
    val synthMs: Long? = null,
    val audioMs: Long? = null,
    val rtf: Double? = null,
    val meanRtf: Double? = null,
    val nativeHeapBytes: Long = 0,
    val error: String? = null,
    /** What the engine was actually given: [text] after TextCleaner + SpeechNormalizer (§3.2). */
    val speakText: String? = null,
    /** QUALITY flow steps, so the governor's notches (5 / 4 / 3) can be timed and compared by ear (spec D14). */
    val numSteps: Int = 5,
)

data class ModelsUiState(
    val models: List<InstalledModel> = emptyList(),
    val importing: Boolean = false,
    /** The last import's rejection, worded by the screen (D11). */
    val message: Rejection? = null,
    val license: LicenseNotice? = null,
    val voiceTest: VoiceTestState = VoiceTestState(),
)

const val SAMPLE_EN: String = "Dr. Smith met 3 friends at 5:30 p.m."
const val SAMPLE_TR: String = "Prof. Dr. Ayşe Kaya 1923'te 3. kez İstanbul'a geldi; %50 indirim vardı."

// v1.8.0: written for the ear audit of Voice 0..9. ES: ¿ ? ¡ !, ñ, "Sr." → Señor, "1.º" → primero.
const val SAMPLE_ES: String = "¿Vendrá mañana el Sr. Núñez? ¡Claro! Su niña cumple años el 1.º de mayo."

// DE: ä ö ü ß, "z. B." → zum Beispiel, and an ordinal date.
const val SAMPLE_DE: String = "Der 3. Oktober ist schön: Käthe hört z. B. fröhliche Grüße von der Straße."

internal fun voiceSample(language: BookLanguage): String = when (language) {
    BookLanguage.EN -> SAMPLE_EN
    BookLanguage.TR -> SAMPLE_TR
    BookLanguage.ES -> SAMPLE_ES
    BookLanguage.DE -> SAMPLE_DE
}

/** Switches the sample with the language; model, voice and steps stay, so one voice can be compared across languages. */
internal fun VoiceTestState.withLanguage(language: BookLanguage): VoiceTestState =
    copy(language = language, text = voiceSample(language))

class ModelsViewModel(
    private val repository: ModelRepository,
    private val importer: ModelImporter,
    private val engines: EngineManager,
) : ViewModel() {
    private val importing = MutableStateFlow(false)
    private val message = MutableStateFlow<Rejection?>(null)
    private val license = MutableStateFlow<LicenseNotice?>(null)
    private val voiceTest = MutableStateFlow(VoiceTestState())
    private val recentRtf = ArrayDeque<Double>()

    val state: StateFlow<ModelsUiState> = combine(
        repository.observeModels(), importing, message, license, voiceTest,
    ) { models, busy, msg, lic, vt ->
        ModelsUiState(models, busy, msg, lic, vt.copy(modelId = vt.modelId ?: models.firstOrNull()?.id))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ModelsUiState())

    fun importArchive(uri: Uri) = runImport { importer.importArchive(uri) }

    fun importFolder(uri: Uri) = runImport { importer.importFolder(uri) }

    private fun runImport(block: suspend () -> ModelImportResult) {
        if (importing.value) return
        viewModelScope.launch {
            importing.value = true
            when (val result = block()) {
                is ModelImportResult.Imported -> license.value = LicenseNotice(result.model.displayName, result.licenseText)
                is ModelImportResult.Rejected -> message.value = result.reason
            }
            importing.value = false
        }
    }

    fun delete(model: InstalledModel) {
        viewModelScope.launch {
            // Never delete files under a resident native engine.
            if (engines.loadedProfile()?.modelId == model.id) releaseEngineNow()
            repository.delete(model)
            voiceTest.update { if (it.modelId == model.id) it.copy(modelId = null) else it }
        }
    }

    fun licenseShown() { license.value = null }

    fun messageShown() { message.value = null }

    fun setText(text: String) = voiceTest.update { it.copy(text = text) }

    fun setLanguage(language: BookLanguage) = voiceTest.update { it.withLanguage(language) }

    fun selectModel(id: String) = voiceTest.update { it.copy(modelId = id, voiceId = 0) }

    fun setVoice(id: Int) = voiceTest.update { it.copy(voiceId = id) }

    fun setNumSteps(steps: Int) = voiceTest.update { it.copy(numSteps = steps) }

    fun speak() {
        val vt = state.value.voiceTest
        val model = state.value.models.firstOrNull { it.id == vt.modelId } ?: return
        if (vt.busy) return
        viewModelScope.launch {
            voiceTest.update { it.copy(busy = true, error = null) }
            try {
                speak(model, vt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: EngineLoadException) {
                voiceTest.update { it.copy(error = "${e.error}: ${e.message}") }
            } catch (e: Exception) {
                voiceTest.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
            } finally {
                voiceTest.update { it.copy(busy = false, nativeHeapBytes = Debug.getNativeHeapAllocatedSize()) }
            }
        }
    }

    private suspend fun speak(model: InstalledModel, vt: VoiceTestState) {
        // PLAN §3.5 baseline: QUALITY 2 threads, ECO 1.
        val profile = EngineProfile(model.kind, model.id, numThreads = if (model.kind == EngineKind.QUALITY) 2 else 1)
        val wasLoaded = engines.loadedProfile() == profile
        val t0 = SystemClock.elapsedRealtime()
        val engine = engines.acquire(profile)
        val loadMs = if (wasLoaded) 0L else SystemClock.elapsedRealtime() - t0
        val sampleRate = engine.sampleRate
        voiceTest.update { it.copy(loadedProfile = profile, voiceCount = engine.voiceCount, loadMs = loadMs) }

        // Same pipeline as a book (§3.2), so the panel hears what playback will: "Dr." → "Doctor", "%50" → "yüzde elli".
        val speakText = SpeechNormalizer.normalize(TextCleaner.clean(vt.text), vt.language)
        voiceTest.update { it.copy(speakText = speakText) }
        val params = SynthesisParams(language = vt.language, voiceId = vt.voiceId, numSteps = vt.numSteps)
        val t1 = SystemClock.elapsedRealtime()
        val pcm = engines.withEngine { it.synthesize(speakText, params, isCancelled = { false }) } ?: return
        val synthMs = SystemClock.elapsedRealtime() - t1
        val audioMs = pcm.size * 1000L / sampleRate
        val rtf = if (audioMs > 0) synthMs.toDouble() / audioMs else null
        rtf?.let {
            recentRtf.addLast(it)
            if (recentRtf.size > RTF_WINDOW) recentRtf.removeFirst()
        }
        voiceTest.update {
            it.copy(synthMs = synthMs, audioMs = audioMs, rtf = rtf, meanRtf = recentRtf.average().takeIf { recentRtf.isNotEmpty() })
        }
        PcmPreview.play(pcm, sampleRate)
    }

    fun releaseEngine() {
        viewModelScope.launch { releaseEngineNow() }
    }

    private suspend fun releaseEngineNow() {
        engines.release()
        voiceTest.update { it.copy(loadedProfile = null, nativeHeapBytes = Debug.getNativeHeapAllocatedSize()) }
    }

    private companion object {
        const val RTF_WINDOW = 10
    }
}
