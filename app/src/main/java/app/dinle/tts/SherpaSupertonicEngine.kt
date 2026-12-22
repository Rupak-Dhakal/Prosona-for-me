// sherpa-onnx 2.0.3 Kotlin API, from Context7 (/k2-fsa/sherpa-onnx) + kotlin-api/Tts.kt. Work only from this list:
// 1. OfflineTts(assetManager = null, config: OfflineTtsConfig) → newFromFile (real paths); init throws if ptr == 0.
// 2. OfflineTtsConfig(model: OfflineTtsModelConfig, ruleFsts, ruleFars, maxNumSentences = 1, silenceScale = 0.2f).
// 3. OfflineTtsModelConfig(vits, matcha, kokoro, zipvoice, kitten, pocket, supertonic, numThreads, debug, provider = "cpu").
// 4. OfflineTtsSupertonicModelConfig(durationPredictor, textEncoder, vectorEstimator, vocoder, ttsJson, unicodeIndexer, voiceStyle).
// 5. OfflineTtsVitsModelConfig(model, lexicon, tokens, dataDir /* IGNORED since 2.0 */, dictDir, noiseScale, noiseScaleW, lengthScale).
// 6. GenerationConfig(silenceScale, speed, sid, …, numSteps = 5, extra: Map<String,String>?, phonemeCodepoints: Array<IntArray>?).
//    Supertonic extra keys: "lang" (default "en"), "seed" (−1 = random), "speed" (else config.speed), "num_steps".
// 7. generateWithConfigAndCallback(text, config, callback: (FloatArray) -> Int): GeneratedAudio(samples: FloatArray, sampleRate).
//    Supertonic calls back once per text chunk (up to 300 chars, so once per segment), when its audio is done, and
//    ignores the answer: a running call cannot be interrupted. PlaybackEngine silences the sink and waits for it.
//    Pass a SherpaProgressCallback, never a lambda: JNI needs invoke([F)Ljava/lang/Integer; (see that class).
// 8. sampleRate(), numSpeakers(), lang() (VITS espeak voice from metadata, "" if none); release: free() (never finalize).
package app.dinle.tts

import app.dinle.core.model.BookLanguage
import app.dinle.core.text.NumberSpeller
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.core.tts.SynthesisParams
import app.dinle.core.tts.TtsEngine
import app.dinle.importer.ModelManifest
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig

/**
 * QUALITY engine (Supertonic 3, 44.1 kHz). Constructed, called and closed only on EngineManager's "tts-synth"
 * thread, which is what makes close() racing generate() impossible (PLAN §3.4).
 */
class SherpaSupertonicEngine(
    override val profile: EngineProfile,
    manifest: ModelManifest.Quality,
) : TtsEngine {
    // Before the native load, so a wrong profile never leaks a model.
    init { require(profile.kind == EngineKind.QUALITY) { "not a QUALITY profile: $profile" } }

    private val tts: OfflineTts = OfflineTts(
        config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = manifest.durationPredictor.path,
                    textEncoder = manifest.textEncoder.path,
                    vectorEstimator = manifest.vectorEstimator.path,
                    vocoder = manifest.vocoder.path,
                    ttsJson = manifest.ttsJson.path,
                    unicodeIndexer = manifest.unicodeIndexer.path,
                    voiceStyle = manifest.voiceBin.path,
                ),
                numThreads = profile.numThreads,
                provider = "cpu",
            ),
        ),
    )
    private var closed = false

    override val sampleRate: Int = tts.sampleRate()
    override val languages: Set<BookLanguage> = manifest.languages
    override val voiceCount: Int = tts.numSpeakers().coerceAtLeast(1) // single-speaker models report 0

    override fun synthesize(text: String, params: SynthesisParams, isCancelled: () -> Boolean): ShortArray? {
        check(!closed) { "engine closed" }
        val spoken = SupertonicGeneration.sanitizeForSupertonic(text, params.language)
        val config = SupertonicGeneration.config(params, voiceCount, spoken)
        val audio = tts.generateWithConfigAndCallback(spoken, config, SherpaProgressCallback(isCancelled))
        if (isCancelled()) return null
        return Pcm.toTrimmedPcm16(audio.samples, audio.sampleRate)
    }

    override fun close() {
        if (closed) return
        closed = true
        tts.free()
    }

}

/** The per-call Supertonic settings, kept apart from the native engine so they are unit-tested. */
internal object SupertonicGeneration {
    private const val SEED = 42

    /**
     * Spec v3 §5.1: [SynthesisParams.speed] is already the final tempo (ProsodyPlanner.calibrateTempo, 0.5..2.0), so it
     * reaches the model unscaled, exactly as on Piper. The old hidden ×1.05 "natural pace" is now the BRISK preset.
     * Vietnamese is the one exception ([modelSpeed]).
     */
    fun config(params: SynthesisParams, voiceCount: Int, text: String): GenerationConfig = GenerationConfig(
        speed = modelSpeed(params, text),
        sid = params.voiceId.coerceIn(0, voiceCount - 1),
        numSteps = params.numSteps,
        // Fixed seed: re-listening to a sentence sounds the same (PLAN §3.5 baseline).
        extra = mapOf("lang" to params.language.tag, "seed" to SEED.toString()),
    )

    /**
     * v1.8.0, measured with sherpa-onnx 2.0.3: the longer a Vietnamese sentence, the more time the model plans for each
     * word, up to about twice what it needs, and it fills that time with stalls and repeated words. Up to
     * [VI_SHORT] characters its pace is right; from [VI_LONG] on it needs [VI_PACE] and at least [VI_SLOWEST], and
     * above [VI_FASTEST] it drops words. With this every length is read at one pace, close to Piper's. It corrects the
     * model's own clock, not the reader's tempo: the planner, the pauses and Piper keep [SynthesisParams.speed].
     */
    private fun modelSpeed(params: SynthesisParams, text: String): Float {
        if (params.language != BookLanguage.VI) return params.speed
        val long = ((text.length - VI_SHORT) / (VI_LONG - VI_SHORT)).coerceIn(0f, 1f)
        val slowest = SLOWEST + (VI_SLOWEST - SLOWEST) * long
        return (params.speed * (1f + (VI_PACE - 1f) * long)).coerceIn(slowest, VI_FASTEST)
    }

    private const val VI_SHORT = 30f
    private const val VI_LONG = 75f
    private const val VI_PACE = 1.6f
    private const val VI_SLOWEST = 1.2f
    private const val VI_FASTEST = 2.0f
    private const val SLOWEST = 0.5f // the least SynthesisParams allows

    private const val COMBINING_CIRCUMFLEX = '\u0302'

    /**
     * Supertonic 3's Turkish voice does not read the circumflex vowels (â î û, from Arabic and Persian loans)
     * reliably, so they are folded to the plain vowel here, on the way into the model only: display text, speakText
     * and every offset keep them. Capital Î becomes dotted İ, because Turkish I without a dot is a different letter
     * (MİLLÎ → MİLLİ). A decomposed vowel + U+0302 folds the same way, and a stray U+0302 is dropped. Every other
     * letter, ç ğ ı İ ö ş ü included, passes through unchanged. Piper is not affected; English text is untouched.
     */
    fun sanitizeForSupertonic(text: String, language: BookLanguage): String = when (language) {
        BookLanguage.TR -> foldCircumflexes(text)
        BookLanguage.HI -> NumberSpeller.spell(dandasToFullStops(text), language)
        BookLanguage.AR -> NumberSpeller.spell(text, language).replace('؛', '،')
        else -> NumberSpeller.spell(text, language)
    }

    // v1.8.0, measured with sherpa-onnx 2.0.3: digits come out garbled in every language but English, their words do not.
    // Turkish has them spelled in speakText already. In Arabic "؛" is not in the model's alphabet and spoils the word
    // before it, while "،" and "؟" pause as "," and "?" do. Harakat are read. Piper needs none of this: espeak-ng reads
    // digits and "؛" itself.

    /**
     * v1.8.0: with sherpa-onnx 2.0.3 the model reads straight through a "॥", and gives a "।" a longer gap than any other
     * full stop. A "." pauses as in every other language. A space before the danda goes; one is added where a word follows.
     */
    private fun dandasToFullStops(text: String): String = danda.replace(text) { m ->
        val next = text.getOrNull(m.range.last + 1)
        if (next != null && next.isLetterOrDigit()) ". " else "."
    }

    private val danda = Regex("\\s*[।॥]+")

    private fun foldCircumflexes(text: String): String {
        if (text.none { it in "âîûÂÎÛ" || it == COMBINING_CIRCUMFLEX }) return text
        val out = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                'â' -> out.append('a')
                'î' -> out.append('i')
                'û' -> out.append('u')
                'Â' -> out.append('A')
                'Î' -> out.append('İ')
                'Û' -> out.append('U')
                // I + U+0302 is a decomposed Î: keep the dot it would have had once folded.
                COMBINING_CIRCUMFLEX -> if (out.isNotEmpty() && out.last() == 'I') out.setCharAt(out.length - 1, 'İ')
                else -> out.append(c)
            }
        }
        return out.toString()
    }
}
