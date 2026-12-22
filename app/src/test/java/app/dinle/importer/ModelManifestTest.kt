package app.dinle.importer

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelManifestTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun File.file(name: String, bytes: Int = 4): File =
        File(this, name).apply { parentFile.mkdirs(); writeBytes(ByteArray(bytes) { 1 }) }

    private fun supertonic(root: File = tmp.newFolder("sherpa-onnx-supertonic-3-tts-int8-2026-05-11")): File = root.apply {
        listOf(
            "duration_predictor.int8.onnx", "text_encoder.int8.onnx", "vector_estimator.int8.onnx",
            "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin",
        ).forEach { file(it) }
    }

    private fun piper(dirName: String, onnx: String): File = tmp.newFolder(dirName).apply {
        file(onnx)
        file("tokens.txt")
        file("espeak-ng-data/tr_dict")
    }

    @Test fun validQuality() {
        val m = (ModelManifest.detect(supertonic()) as ManifestResult.Valid).manifest as ModelManifest.Quality
        assertEquals(EngineKind.QUALITY, m.kind)
        assertEquals(BookLanguage.entries.toSet(), m.languages)
        assertEquals("vocoder.int8.onnx", m.vocoder.name)
        assertEquals(7, m.requiredFiles.size)
    }

    @Test fun validEcoTurkish() {
        val m = (ModelManifest.detect(piper("vits-piper-tr_TR-fettah-medium", "tr_TR-fettah-medium.onnx")) as ManifestResult.Valid)
            .manifest as ModelManifest.Eco
        assertEquals(EngineKind.ECO, m.kind)
        assertEquals(BookLanguage.TR, m.language)
        assertEquals("tr_TR-fettah-medium.onnx", m.model.name)
        assertEquals("espeak-ng-data", m.espeakData.name)
    }

    @Test fun validEcoEnglishFromDirectoryName() {
        val m = (ModelManifest.detect(piper("vits-piper-en_US-amy-low", "model.onnx")) as ManifestResult.Valid).manifest
        assertEquals(setOf(BookLanguage.EN), m.languages)
    }

    @Test fun validEcoSpanishAndGerman() {
        fun languageOf(dir: String, onnx: String) = (ModelManifest.detect(piper(dir, onnx)) as ManifestResult.Valid).manifest.languages
        assertEquals(setOf(BookLanguage.ES), languageOf("vits-piper-es_ES-davefx-medium", "es_ES-davefx-medium.onnx"))
        assertEquals(setOf(BookLanguage.ES), languageOf("vits-piper-es_MX-claude-high", "model.onnx"))
        assertEquals(setOf(BookLanguage.DE), languageOf("vits-piper-de_DE-thorsten-medium", "de_DE-thorsten-medium.onnx"))
    }

    @Test fun aLocaleMustStandOnItsOwn() { // "de_" or "es_" inside a voice name is not a language
        val dir = piper("vits-piper-el_GR-code_de_xx", "el_GR-code_de_xx.onnx")
        assertEquals(Rejection.UnknownLanguage, (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
    }

    /** From Piper's own file beside the model, never from the language: uk_UA-lada reads phonemes. */
    @Test fun aVoiceTrainedOnLettersIsKnownByItsConfig() {
        fun readsLetters(config: String?): Boolean {
            val dir = piper("vits-piper-uk_UA-voice-medium${config.hashCode()}", "uk_UA-voice-medium.onnx")
            if (config != null) File(dir, "uk_UA-voice-medium.onnx.json").writeText(config)
            return ((ModelManifest.detect(dir) as ManifestResult.Valid).manifest as ModelManifest.Eco).readsLetters
        }
        assertTrue(readsLetters("{\"espeak\": {\"voice\": \"uk\"}, \"phoneme_type\": \"text\", \"num_speakers\": 3}"))
        assertFalse(readsLetters("{\"phoneme_type\": \"espeak\"}"))
        assertFalse(readsLetters("{\"espeak\": {\"voice\": \"uk\"}}")) // voices from before the field existed
        assertFalse(readsLetters(null))
    }

    @Test fun theLaterVoicesAreRecognised() {
        listOf(
            "fr_FR-siwis-medium", "pt_BR-faber-medium", "pt_PT-tugao-medium", "id_ID-news_tts-medium", "vi_VN-vais1000-medium",
            "sv_SE-nst-medium", "da_DK-talesyntese-medium", "fi_FI-harri-medium", "it_IT-paola-medium", "nl_BE-nathalie-medium",
            "pl_PL-gosia-medium", "cs_CZ-jirka-medium", "hu_HU-anna-medium", "ro_RO-mihai-medium",
            "uk_UA-ukrainian_tts-medium", "uk_UA-lada-x_low", "ru_RU-irina-medium", "ru_RU-denis-medium",
            "hi_IN-pratham-medium", "hi_IN-priyamvada-medium", "ar_JO-kareem-medium", "ar_JO-kareem-low",
        ).forEach { voice ->
            val found = (ModelManifest.detect(piper("vits-piper-$voice", "$voice.onnx")) as ManifestResult.Valid).manifest.languages
            assertEquals(setOf(BookLanguage.fromTag(voice)), found)
        }
    }

    @Test fun croatianIsReadByTheMainVoiceAlone() {
        assertTrue(BookLanguage.HR in ModelManifest.QUALITY_LANGUAGES)
        val dir = piper("vits-piper-hr_HR-voice-medium", "hr_HR-voice-medium.onnx")
        assertEquals(Rejection.UnknownLanguage, (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
        assertTrue("Hrvatski" !in ModelManifest.supportedPiperVoices())
    }

    @Test fun everyOtherBookLanguageHasAPiperLocale() {
        (BookLanguage.entries - BookLanguage.HR).forEach { language ->
            val name = "vits-piper-${language.tag}_${language.tag.uppercase()}-voice-medium"
            val found = (ModelManifest.detect(piper(name, "model.onnx")) as ManifestResult.Valid).manifest.languages
            assertEquals(setOf(language), found)
        }
    }

    @Test fun thePiperLocaleFollowsTheLanguageList() {
        val today = ModelManifest.piperLocaleRegex(listOf("en", "tr", "es", "de"))
        val later = ModelManifest.piperLocaleRegex(listOf("en", "pt", "pl"))
        fun Regex.language(name: String) = find(name)?.groupValues?.get(1)
        assertEquals("en", today.language("en_US-lessac-medium.onnx"))
        assertEquals(null, today.language("pt_BR-faber-medium.onnx"))
        assertEquals("pt", later.language("pt_BR-faber-medium.onnx"))
        assertEquals("pl", later.language("vits-piper-pl_PL-gosia-medium"))
        assertEquals(null, later.language("tr_TR-fettah-medium.onnx"))
        assertEquals(null, later.language("fr_FR-code_pl_xx"))
    }

    @Test fun singleWrapperDirectoryIsDescended() {
        val outer = tmp.newFolder(".staging-1")
        supertonic(File(outer, "sherpa-onnx-supertonic-3-tts-int8-2026-05-11").apply { mkdirs() })
        val m = (ModelManifest.detect(outer) as ManifestResult.Valid).manifest
        assertEquals("sherpa-onnx-supertonic-3-tts-int8-2026-05-11", m.dir.name)
    }

    @Test fun qualityMissingFileIsRejected() {
        val dir = supertonic().also { File(it, "voice.bin").delete() }
        val r = ModelManifest.detect(dir) as ManifestResult.Rejected
        assertEquals(Rejection.MissingFiles(listOf("voice.bin")), r.reason)
    }

    @Test fun emptyFileIsRejected() {
        val dir = supertonic().also { File(it, "tts.json").writeBytes(ByteArray(0)) }
        val r = ModelManifest.detect(dir) as ManifestResult.Rejected
        assertEquals(Rejection.EmptyFiles(listOf("tts.json")), r.reason)
    }

    @Test fun ecoMissingTokensIsRejected() {
        val dir = piper("vits-piper-tr_TR-fettah-medium", "tr_TR-fettah-medium.onnx").also { File(it, "tokens.txt").delete() }
        assertEquals(Rejection.MissingFiles(listOf("tokens.txt")), (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
    }

    @Test fun ecoTwoOnnxFilesIsRejected() {
        val dir = piper("vits-piper-tr_TR-fettah-medium", "tr_TR-fettah-medium.onnx").also { it.file("other.onnx") }
        val r = ModelManifest.detect(dir) as ManifestResult.Rejected
        assertTrue(r.reason is Rejection.MultipleOnnx)
    }

    @Test fun ecoUnsupportedLanguageIsRejected() {
        val dir = piper("vits-piper-zh_CN-huayan-medium", "zh_CN-huayan-medium.onnx")
        assertEquals(Rejection.UnknownLanguage, (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
    }

    @Test fun ecoEmptyEspeakDataIsRejected() {
        val dir = piper("vits-piper-tr_TR-fettah-medium", "tr_TR-fettah-medium.onnx")
        File(dir, "espeak-ng-data").deleteRecursively()
        File(dir, "espeak-ng-data").mkdirs()
        assertEquals(Rejection.MissingFiles(listOf("espeak-ng-data/")), (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
    }

    @Test fun unrelatedDirectoryIsRejected() {
        val dir = tmp.newFolder("photos").apply { file("cat.jpg"); file("README.md") }
        assertEquals(Rejection.Unrecognized, (ModelManifest.detect(dir) as ManifestResult.Rejected).reason)
    }

    @Test fun emptyDirectoryIsRejected() {
        assertEquals(Rejection.Unrecognized, (ModelManifest.detect(tmp.newFolder("empty")) as ManifestResult.Rejected).reason)
    }
}
