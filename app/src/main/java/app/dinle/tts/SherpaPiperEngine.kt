package app.dinle.tts

import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import app.dinle.core.tts.TtsEngine
import app.dinle.importer.ModelManifest
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig

/**
 * ECO engine (Piper/VITS, one language, 22.05 kHz). sherpa-onnx ≥ 2.0 ignores `dataDir`, so text is phonemized
 * by [phonemizer] and passed as phoneme codepoints; a voice trained on letters gets [PiperLetters] instead. The
 * API list is at the top of SherpaSupertonicEngine.kt.
 * "tts-synth" thread only.
 */
class SherpaPiperEngine(
    override val profile: EngineProfile,
    private val manifest: ModelManifest.Eco,
    private val phonemizer: EspeakPhonemizer,
) : TtsEngine {
    private val tts: OfflineTts
    private val language: BookLanguage = manifest.language
    private var closed = false

    init {
        require(profile.kind == EngineKind.ECO) { "not an ECO profile: $profile" }
        if (!manifest.readsLetters) phonemizer.ensureInitialized(manifest.espeakData)
        tts = OfflineTts(
            config = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(model = manifest.model.path, tokens = manifest.tokens.path),
                    numThreads = profile.numThreads,
                    provider = "cpu",
                ),
            ),
        )
    }

    override val sampleRate: Int = tts.sampleRate()
    override val languages: Set<BookLanguage> = setOf(language)
    override val voiceCount: Int = tts.numSpeakers().coerceAtLeast(1) // single-speaker models report 0

    /** The espeak voice the model was trained with (from its metadata); the language default otherwise. */
    private val espeakVoice: String = tts.lang().ifEmpty { LanguageProfile.of(language).espeakVoice }

    override fun synthesize(text: String, params: SynthesisParams, isCancelled: () -> Boolean): ShortArray? {
        check(!closed) { "engine closed" }
        require(params.language == language) { "this voice speaks ${language.tag}, not ${params.language.tag}" }
        val sentences = if (manifest.readsLetters) {
            PiperLetters.sentences(text, language)
        } else {
            PiperSentences.prepare(phonemizer.phonemize(PiperSentences.joinAbbreviations(text, language), espeakVoice))
        }
        if (sentences.isEmpty()) return ShortArray(0)
        val sid = params.voiceId.coerceIn(0, voiceCount - 1)
        // One sherpa call per sentence (see PiperSentences): every sentence is spoken, cancel checked between them.
        val samples = PiperSentences.synthesizeAll(sentences, isCancelled) { sentence ->
            val config = GenerationConfig(
                speed = params.speed, // sherpa applies it as length_scale / speed
                sid = sid,
                phonemeCodepoints = arrayOf(sentence),
            )
            // Text is already phonemes or letters; sherpa wants "" when phonemeCodepoints is set.
            tts.generateWithConfigAndCallback("", config, SherpaProgressCallback(isCancelled)).samples
        } ?: return null
        return Pcm.toTrimmedPcm16(samples, sampleRate)
    }

    override fun close() {
        if (closed) return
        closed = true
        tts.free()
    }
}
