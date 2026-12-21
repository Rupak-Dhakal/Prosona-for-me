package app.dinle.playback

import app.dinle.core.model.BookLanguage
import app.dinle.core.tts.EngineKind
import app.dinle.core.tts.EngineProfile
import app.dinle.data.InstalledModel
import app.dinle.data.Settings
import app.dinle.importer.ModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.8.0: which installed model reads a Spanish or German book. */
class ProfileResolverTest {
    private val quality =
        InstalledModel("q", EngineKind.QUALITY, "Q", "/q", ModelManifest.QUALITY_LANGUAGES, 1, 44_100, 10, "L", 1)

    private fun eco(language: BookLanguage, installedAt: Long = 1) =
        InstalledModel("e-${language.tag}", EngineKind.ECO, "E", "/e", setOf(language), 1, 22_050, 1, "L", installedAt)

    @Test fun oneSupertonicPackServesEveryLanguageOnTheSameProfile() {
        // Equal profiles are what keeps the engine resident between books of different languages.
        val profiles = BookLanguage.entries.map { ProfileResolver.profile(EngineKind.QUALITY, it, Settings(), listOf(quality)) }
        assertEquals(setOf(EngineProfile(EngineKind.QUALITY, "q", numThreads = 2)), profiles.toSet())
    }

    @Test fun aLighterVoiceOfAnotherLanguageIsNeverUsed() {
        val models = listOf(quality, eco(BookLanguage.EN), eco(BookLanguage.TR))
        assertNull(ProfileResolver.profile(EngineKind.ECO, BookLanguage.ES, Settings(), models))
        assertNull(ProfileResolver.profile(EngineKind.ECO, BookLanguage.DE, Settings(), models))
        // Not even one that Settings names for it.
        val stale = Settings(ecoModelIds = mapOf(BookLanguage.DE to "e-en"))
        assertNull(ProfileResolver.profile(EngineKind.ECO, BookLanguage.DE, stale, models))
    }

    @Test fun aMatchingLighterVoiceIsFoundOnOneThread() {
        val models = listOf(quality, eco(BookLanguage.EN, installedAt = 9), eco(BookLanguage.ES), eco(BookLanguage.DE))
        for (language in listOf(BookLanguage.ES, BookLanguage.DE)) {
            assertEquals(
                EngineProfile(EngineKind.ECO, "e-${language.tag}", numThreads = 1),
                ProfileResolver.profile(EngineKind.ECO, language, Settings(), models),
            )
        }
    }

    @Test fun theVoicePickedByHandIsKeptPerLanguage() {
        for (voice in 0..9) {
            val s = Settings().withVoice(EngineKind.QUALITY, BookLanguage.ES, voice)
            assertEquals(voice, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.ES, s, 1f).voiceId)
            assertEquals(0, ProfileResolver.params(EngineKind.QUALITY, BookLanguage.DE, s, 1f).voiceId)
        }
    }
}
