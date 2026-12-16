package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind.ECO
import app.dinle.core.tts.EngineKind.QUALITY
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A3.1 P0-1: the Listening sheet's engine pick, and Auto-Eco's "Use Quality", reach the engine unless they change nothing. */
class EngineChoiceTest {
    @Test
    fun `picking Eco during Auto-Eco reaches the engine, so it is saved`() {
        // Auto-Eco plays ECO while the saved choice is still QUALITY.
        assertTrue(forwardsEngineChoice(ECO, playing = ECO, saved = QUALITY))
    }

    @Test
    fun `picking Quality during Auto-Eco reaches the engine`() {
        assertTrue(forwardsEngineChoice(QUALITY, playing = ECO, saved = QUALITY))
    }

    @Test
    fun `a different engine reaches the engine`() {
        assertTrue(forwardsEngineChoice(ECO, playing = QUALITY, saved = QUALITY))
        assertTrue(forwardsEngineChoice(QUALITY, playing = ECO, saved = ECO))
        assertTrue(forwardsEngineChoice(ECO, playing = null, saved = QUALITY))
    }

    @Test
    fun `the engine already playing and saved is a no-op`() {
        assertFalse(forwardsEngineChoice(QUALITY, playing = QUALITY, saved = QUALITY))
        assertFalse(forwardsEngineChoice(ECO, playing = ECO, saved = ECO))
    }

    @Test
    fun `with nothing playing, the saved engine is a no-op`() {
        assertFalse(forwardsEngineChoice(ECO, playing = null, saved = ECO))
    }
}
