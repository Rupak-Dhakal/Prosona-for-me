package app.dinle.playback

import app.dinle.core.cast.VoiceCastMode
import app.dinle.core.prosody.ProsodyPreset
import app.dinle.core.tts.EngineKind

/** Why playback runs below what the user chose (spec v3 A3). */
enum class DowngradeReason {
    NONE,
    THERMAL,
    RUNWAY,

    /** The ADAPTIVE governor's power cause: battery saver on, or a low battery while unplugged. */
    POWER_SAVER,
    ;

    companion object {
        fun of(cause: ResourceGovernor.Cause?): DowngradeReason = when (cause) {
            null -> NONE
            ResourceGovernor.Cause.THERMAL -> THERMAL
            ResourceGovernor.Cause.RUNWAY -> RUNWAY
            ResourceGovernor.Cause.POWER -> POWER_SAVER
        }
    }
}

/**
 * Spec v3 A3: what is really playing, next to what the user chose (DataStore's `engine`, the book's voice cast mode),
 * which the frozen PlaybackState cannot carry. A read-only readout of the PlaybackEngine actor: nothing in it is ever
 * written back to DataStore or Room, so Auto-Eco and the governor change it without touching a preference.
 */
data class EffectivePlaybackState(
    /** The engine synthesizing now; null before the first Play. */
    val effectiveEngine: EngineKind? = null,
    /** MULTI_VOICE only while a cast is really voiced on QUALITY; ECO, no cast or a single-voice book read in one. */
    val effectiveNarrationMode: VoiceCastMode = VoiceCastMode.SINGLE_VOICE,
    /** The governor's level for the next segment (synthesis runs ahead of the ear). */
    val governorLevel: ResourceGovernor.Level = ResourceGovernor.Level.FULL,
    /** Lowered QUALITY audio is being heard (PlaybackState.degraded). */
    val degraded: Boolean = false,
    /** Why the engine or its steps are below the user's choice: Auto-Eco's cause, or the cause of a degraded run. */
    val downgradeReason: DowngradeReason = DowngradeReason.NONE,
    val prosodyPreset: ProsodyPreset = ProsodyPreset.DEFAULT,
)
