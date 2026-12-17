package app.dinle.ui.common

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.data.InstalledModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

/** v1.7.1: raw pack ids stay inside Manage voice packs; everywhere else a pack has a friendly name. */
class VoicePackNamesTest {
    private fun model(id: String, kind: EngineKind, installedAt: Long = 1) =
        InstalledModel(id, kind, displayName = id, "/m/$id", setOf(BookLanguage.EN), 1, 22_050, 1, "MIT", installedAt)

    @Test
    fun piperIdsBecomeTheirSpeakerName() {
        assertEquals("Lessac", VoicePackNames.speakerName(model("vits-piper-en_US-lessac-medium", EngineKind.ECO)))
        assertEquals("Fettah", VoicePackNames.speakerName(model("vits-piper-tr_TR-fettah-medium", EngineKind.ECO)))
        assertEquals("Amy", VoicePackNames.speakerName(model("vits-piper-en_US-amy-x_low", EngineKind.ECO)))
        assertEquals(
            "Northern English Male",
            VoicePackNames.speakerName(model("vits-piper-en_GB-northern_english_male-medium", EngineKind.ECO)),
        )
    }

    @Test
    fun idsWithoutASpeakerHaveNone() {
        assertNull(VoicePackNames.speakerName(model("sherpa-onnx-supertonic-3-tts-int8-2026-01-01", EngineKind.QUALITY)))
        assertNull(VoicePackNames.speakerName(model("supertonic-1765000000000", EngineKind.QUALITY)))
        assertNull(VoicePackNames.speakerName(model("piper-en-1765000000000", EngineKind.ECO)))
    }

    @Test
    fun titleCasingIgnoresATurkishDefaultLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("Ian", VoicePackNames.speakerName(model("vits-piper-en_GB-ian-medium", EngineKind.ECO)))
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun labelsNeverShowARawIdAndNumberRepeats() {
        val models = listOf(
            model("sherpa-onnx-supertonic-3-tts-int8-b", EngineKind.QUALITY, installedAt = 2),
            model("sherpa-onnx-supertonic-3-tts-int8-a", EngineKind.QUALITY, installedAt = 1),
            model("vits-piper-en_US-lessac-medium", EngineKind.ECO),
        )
        val labels = VoicePackNames.labels(models, fallback = "Installed voice pack")
        assertEquals("Installed voice pack 1", labels["sherpa-onnx-supertonic-3-tts-int8-a"])
        assertEquals("Installed voice pack 2", labels["sherpa-onnx-supertonic-3-tts-int8-b"])
        assertEquals("Lessac", labels["vits-piper-en_US-lessac-medium"])
        labels.values.forEach { label ->
            listOf("sherpa", "onnx", "supertonic", "vits", "piper").forEach { assertFalse(label, label.lowercase().contains(it)) }
        }
        assertEquals(mapOf("x" to "Installed voice pack"), VoicePackNames.labels(listOf(model("x", EngineKind.QUALITY)), "Installed voice pack"))
    }
}
