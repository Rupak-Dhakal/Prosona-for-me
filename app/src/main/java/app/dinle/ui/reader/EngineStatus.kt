package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState

/**
 * A4: the calm line under the Listening sheet's Standard | Power Saver row when what plays differs from the preference.
 * The row itself always shows the preference (Settings' `engine`); this only reads PlaybackEngine.runtimeState, so
 * Auto-Eco and the governor never look like a changed choice, and nothing here is ever saved.
 */
enum class RuntimeNotice {
    /** Auto-Eco: Power Saver reads while the phone cools down. */
    AUTO_HOT,

    /** Auto-Eco: Power Saver reads because Standard could not keep up. */
    AUTO_RUNWAY,

    /** Standard is heard lowered, to keep playback smooth. */
    LOWERED,

    /** Standard is heard lowered while the phone cools down. */
    LOWERED_HOT,

    /** Standard is heard lowered to save battery (the ADAPTIVE governor's power cause). */
    LOWERED_BATTERY,

    /** Another engine plays than the one preferred, with no downgrade behind it (a switch still loading, say). */
    OTHER_ENGINE,
    ;

    /** Auto-Eco can be ended right here: picking Standard again reaches the engine (forwardsEngineChoice). */
    val offersStandard: Boolean get() = this == AUTO_HOT || this == AUTO_RUNWAY
}

/** Null before the first Play and whenever the engine heard is the one preferred, at full steps. */
fun runtimeNotice(preferred: EngineKind, runtime: EffectivePlaybackState): RuntimeNotice? {
    val playing = runtime.effectiveEngine ?: return null
    return when {
        playing == EngineKind.ECO && preferred == EngineKind.QUALITY -> when (runtime.downgradeReason) {
            DowngradeReason.THERMAL -> RuntimeNotice.AUTO_HOT
            DowngradeReason.RUNWAY -> RuntimeNotice.AUTO_RUNWAY
            else -> RuntimeNotice.OTHER_ENGINE
        }
        playing == EngineKind.QUALITY && runtime.degraded -> when (runtime.downgradeReason) {
            DowngradeReason.THERMAL -> RuntimeNotice.LOWERED_HOT
            DowngradeReason.POWER_SAVER -> RuntimeNotice.LOWERED_BATTERY
            else -> RuntimeNotice.LOWERED
        }
        playing != preferred -> RuntimeNotice.OTHER_ENGINE
        else -> null
    }
}

/** A4: the dock's engine pill names the engine heard now; Auto-Eco is marked, so it never reads as the user's choice. */
enum class EnginePill { STANDARD, STANDARD_LOWERED, POWER_SAVER, POWER_SAVER_AUTO }

fun enginePill(engine: EngineKind, degraded: Boolean, reason: DowngradeReason): EnginePill = when {
    engine == EngineKind.ECO && (reason == DowngradeReason.THERMAL || reason == DowngradeReason.RUNWAY) -> EnginePill.POWER_SAVER_AUTO
    engine == EngineKind.ECO -> EnginePill.POWER_SAVER
    degraded -> EnginePill.STANDARD_LOWERED
    else -> EnginePill.STANDARD
}
