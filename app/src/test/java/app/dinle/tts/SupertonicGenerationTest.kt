package app.dinle.tts

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.SynthesisParams
import org.junit.Assert.assertEquals
import org.junit.Test

/** Spec v3 §5.1: Supertonic gets the planner's tempo as is; the hidden 1.05 baseline is gone. */
class SupertonicGenerationTest {
    @Test
    fun normalSpeedReachesTheModelAsOnePointZero() {
        val config = SupertonicGeneration.config(SynthesisParams(BookLanguage.TR, speed = 1.0f), voiceCount = 10)
        assertEquals(1.0f, config.speed, 0f)
    }

    @Test
    fun theCalibratedTempoIsForwardedUnscaled() {
        for (speed in listOf(0.5f, 0.9f, 0.96f, 1.05f, 2.0f)) {
            val config = SupertonicGeneration.config(SynthesisParams(BookLanguage.EN, speed = speed), voiceCount = 10)
            assertEquals("speed $speed", speed, config.speed, 0f)
        }
    }

    @Test
    fun stepsLanguageSeedAndSpeakerAreKept() {
        val config = SupertonicGeneration.config(
            SynthesisParams(BookLanguage.TR, voiceId = 12, speed = 0.9f, numSteps = 3),
            voiceCount = 10,
        )
        assertEquals(3, config.numSteps)
        assertEquals(9, config.sid) // clamped to the model's speakers
        assertEquals(mapOf("lang" to "tr", "seed" to "42"), config.extra)
    }
}
