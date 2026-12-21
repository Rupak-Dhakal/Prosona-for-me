package app.dinle.core.cast

import app.dinle.core.model.BookLanguage
import app.dinle.core.cast.VoiceAgeTone.ADULT
import app.dinle.core.cast.VoiceAgeTone.MATURE
import app.dinle.core.cast.VoiceAgeTone.YOUNG
import app.dinle.core.cast.VoiceGender.FEMALE
import app.dinle.core.cast.VoiceGender.MALE

/**
 * One Supertonic 3 speaker as heard in a language. [score] is the Phase 0 ear audit (1–5); only voices scoring 3.0 or
 * more are [autoCastEligible]. Every voice stays selectable by hand.
 */
data class VoiceProfile(
    val id: Int,
    val gender: VoiceGender,
    val ageTone: VoiceAgeTone,
    val score: Float,
    val narratorEligible: Boolean,
    val autoCastEligible: Boolean,
)

/**
 * v1.5.0 spec §2.1: the locked voice catalog. Supertonic 3 ships voices 0–9 inside one model, so a speaker is only
 * the per-call voice id; nothing here ever reloads a model.
 */
object VoiceCatalog {
    const val VOICE_COUNT: Int = 10

    /** Below this an auto-assigned voice would be noticed as worse than the narrator's. */
    const val AUTO_CAST_MIN_SCORE: Float = 3.0f

    private val english: List<VoiceProfile> = listOf(
        VoiceProfile(0, FEMALE, YOUNG, 3.0f, narratorEligible = false, autoCastEligible = true),
        VoiceProfile(1, FEMALE, ADULT, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(2, FEMALE, MATURE, 3.0f, narratorEligible = false, autoCastEligible = true),
        VoiceProfile(3, FEMALE, ADULT, 3.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(4, FEMALE, ADULT, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(5, MALE, YOUNG, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(6, MALE, MATURE, 3.5f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(7, MALE, YOUNG, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(8, MALE, ADULT, 3.0f, narratorEligible = false, autoCastEligible = true),
        VoiceProfile(9, MALE, MATURE, 5.0f, narratorEligible = true, autoCastEligible = true),
    )

    // Turkish voice 5 has a constant scraping noise behind it: it must never be chosen automatically.
    private val turkish: List<VoiceProfile> = listOf(
        VoiceProfile(0, FEMALE, ADULT, 1.5f, narratorEligible = false, autoCastEligible = false),
        VoiceProfile(1, FEMALE, YOUNG, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(2, FEMALE, ADULT, 2.0f, narratorEligible = false, autoCastEligible = false),
        VoiceProfile(3, FEMALE, YOUNG, 3.5f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(4, FEMALE, ADULT, 2.0f, narratorEligible = false, autoCastEligible = false),
        VoiceProfile(5, MALE, YOUNG, 1.0f, narratorEligible = false, autoCastEligible = false),
        VoiceProfile(6, MALE, MATURE, 4.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(7, MALE, YOUNG, 3.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(8, MALE, ADULT, 5.0f, narratorEligible = true, autoCastEligible = true),
        VoiceProfile(9, MALE, MATURE, 4.0f, narratorEligible = true, autoCastEligible = true),
    )

    /**
     * Provisional Spanish and German profiles, until their ear audit: the speakers' genders are the same in every
     * language heard so far (0–4 female, 5–9 male), but age, quality and narrator fit are unknown. Score 0 and
     * auto-cast off, so Persona assigns no ES or DE voice on its own; every voice stays selectable by hand.
     */
    private val provisional: List<VoiceProfile> = (0 until VOICE_COUNT).map { id ->
        VoiceProfile(id, if (id < 5) FEMALE else MALE, ADULT, 0f, narratorEligible = false, autoCastEligible = false)
    }

    fun profiles(language: BookLanguage): List<VoiceProfile> = when (language) {
        BookLanguage.EN -> english
        BookLanguage.TR -> turkish
        BookLanguage.ES, BookLanguage.DE -> provisional
    }

    /** False while [language] has only [provisional] profiles: no voice can be called unfit for it yet. */
    fun isAudited(language: BookLanguage): Boolean = when (language) {
        BookLanguage.EN, BookLanguage.TR -> true
        BookLanguage.ES, BookLanguage.DE -> false
    }

    /** The profile of voice [id] (clamped to 0..9, as the engine clamps a speaker id). */
    fun profile(language: BookLanguage, id: Int): VoiceProfile = profiles(language)[id.coerceIn(0, VOICE_COUNT - 1)]

    fun autoCastVoices(language: BookLanguage): List<VoiceProfile> = profiles(language).filter { it.autoCastEligible }
}
