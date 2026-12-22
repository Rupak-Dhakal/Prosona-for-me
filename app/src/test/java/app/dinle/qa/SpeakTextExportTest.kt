package app.dinle.qa

import app.dinle.core.epub.BookIndexer
import app.dinle.core.epub.RawBlock
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BlockKind
import app.dinle.core.model.BookLanguage
import app.dinle.core.model.TEXT_PIPELINE_VERSION
import app.dinle.core.prosody.ProsodyPlanner
import app.dinle.core.prosody.SegmentContext
import app.dinle.core.text.SpeechNormalizer
import app.dinle.core.text.TextCleaner
import app.dinle.core.tts.SynthesisParams
import app.dinle.data.Settings
import app.dinle.playback.CommaBreathStitcher
import app.dinle.tts.PiperLetters
import app.dinle.tts.PiperSentences
import app.dinle.tts.SupertonicGeneration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Track B's bridge: runs the probe corpus through the app's own code (cleaner, segmenter, normalizer, prosody planner,
 * comma breaths and each engine's last text step) and writes what would reach sherpa-onnx, for the Python harness.
 * It re-implements nothing, so the "virtual ear" hears the strings the phone would speak.
 */
class SpeakTextExportTest {
    @Test
    fun exportSpeakText() {
        val probes = System.getProperty("releaseQa.probes")
        assumeTrue("no -PreleaseQa.probes: nothing to export", probes != null)
        val rows = File(probes!!).readLines().filter { it.isNotBlank() }.map { it.split('\t', limit = 3) }
        assertEquals("every book language has probes", BookLanguage.entries.map { it.tag }.toSet(), rows.map { it[0] }.toSet())

        val settings = Settings() // a new install: preset, speed and pause scale
        val out = StringBuilder()
        out.append("{\"pipelineVersion\":$TEXT_PIPELINE_VERSION,\"preset\":${settings.prosodyPreset.name.json()},\"languages\":{")
        out.append(
            BookLanguage.entries.joinToString(",") { language ->
                val profile = LanguageProfile.of(language)
                "${language.tag.json()}:{\"supertonic\":${profile.readBySupertonic},\"piper\":${profile.hasPiperVoices}," +
                    "\"espeakVoice\":${profile.espeakVoice.json()},\"previewLine\":${chunks(profile.previewLine, language, settings)}," +
                    "\"voiceTestLine\":${chunks(profile.voiceTestLine, language, settings)}}"
            },
        )
        out.append("},\"probes\":[")
        out.append(
            rows.joinToString(",") { (tag, id, text) ->
                "{\"lang\":${tag.json()},\"id\":${id.json()},\"chunks\":${chunks(text, BookLanguage.fromTag(tag)!!, settings)}}"
            },
        )
        out.append("]}")
        val file = File(System.getProperty("releaseQa.out")!!, "speaktext.json")
        file.parentFile!!.mkdirs()
        file.writeText(out.toString())
        assertTrue(file.length() > 0)
    }

    /** One object per segment, as the pipeline would synthesize it: one call, or one per comma clause. */
    private fun chunks(text: String, language: BookLanguage, settings: Settings): String {
        val cleaned = TextCleaner.clean(text, language)
        val chapter = BookIndexer.assemble(0, listOf(RawBlock(BlockKind.PARAGRAPH, cleaned)), language)
        return chapter.segments.indices.joinToString(",", "[", "]") { i ->
            val segment = chapter.segments[i]
            val display = chapter.text.substring(segment.start, segment.end)
            val plan = ProsodyPlanner.plan(
                SegmentContext.of(chapter, i), language, settings.prosodyPreset, settings.speed, settings.pauseScale,
            )
            val clauses = runBlocking {
                CommaBreathStitcher.prepare(display, language) { s, e -> SpeechNormalizer.normalize(display.substring(s, e), language) }
            }
            val calls = if (CommaBreathStitcher.breathes(plan.commaPauseMs, clauses)) clauses else listOf(segment.speakText)
            val params = SynthesisParams(language, speed = plan.ttsSpeed)
            val supertonic = calls.map { SupertonicGeneration.sanitizeForSupertonic(it, language) }
            val generations = supertonic.map { SupertonicGeneration.config(params, voiceCount = 10, text = it) }
            val generation = generations.first()
            "{\"display\":${display.json()},\"speakText\":${segment.speakText.json()}," +
                "\"supertonic\":${supertonic.json()}," +
                "\"piper\":${calls.map { PiperSentences.joinAbbreviations(it, language) }.json()}," +
                "\"piperLetters\":${calls.joinToString(",", "[", "]") { call ->
                    PiperLetters.sentences(call, language).map { String(it, 0, it.size) }.json()
                }}," +
                "\"speed\":${plan.ttsSpeed},\"supertonicSpeeds\":${generations.map { it.speed }},\"numSteps\":${generation.numSteps},\"seed\":${generation.extra!!.getValue("seed")}," +
                "\"gapMs\":${plan.trailingPauseMs},\"commaPauseMs\":${plan.commaPauseMs}}"
        }
    }

    private fun List<String>.json(): String = joinToString(",", "[", "]") { it.json() }

    private fun String.json(): String = buildString {
        append('"')
        for (c in this@json) if (c == '"' || c == '\\' || c < ' ' || c > '~') append("\\u%04x".format(java.util.Locale.ROOT, c.code)) else append(c)
        append('"')
    }
}
