package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind
import app.dinle.playback.DowngradeReason
import app.dinle.playback.EffectivePlaybackState

/**
 * v1.7.1: the calm line in the Listening sheet while the automatic safety net is engaged. There is no engine choice to
 * show beside it any more (the main voice is always preferred); this only reads PlaybackEngine.runtimeState, so the
 * safety net never looks like a changed choice, nothing here is ever saved, and no notice offers a manual override.
 */
enum class RuntimeNotice {
    /** The lighter voice reads while the device cools down; the main voice returns on its own. */
    AUTO_HOT,

    /** The lighter voice reads because the main voice could not keep up; it is tried again next session. */
    AUTO_RUNWAY,

    /** The main voice is heard lightened (fewer steps), to keep playback smooth. */
    LOWERED,

    /** The main voice is heard lightened while the device cools down. */
    LOWERED_HOT,

    /** The lighter voice reads with no safety-net cause: this book's language has no main voice installed. */
    OTHER_ENGINE,
}

/** Null before the first Play and whenever the main voice is heard at full steps. */
fun runtimeNotice(runtime: EffectivePlaybackState): RuntimeNotice? = when (runtime.effectiveEngine) {
    null -> null
    EngineKind.ECO -> when (runtime.downgradeReason) {
        DowngradeReason.THERMAL -> RuntimeNotice.AUTO_HOT
        DowngradeReason.RUNWAY -> RuntimeNotice.AUTO_RUNWAY
        else -> RuntimeNotice.OTHER_ENGINE
    }
    EngineKind.QUALITY -> when {
        !runtime.degraded -> null
        runtime.downgradeReason == DowngradeReason.THERMAL -> RuntimeNotice.LOWERED_HOT
        // The battery cause belonged to the retired Save-battery switch; any other lowering reads as smoothness.
        else -> RuntimeNotice.LOWERED
    }
}

/**
 * The dock's voice pill names the voice heard now in friendly words (Main voice / Lighter voice); the safety net is
 * marked "· auto", so it never reads as the user's choice.
 */
enum class EnginePill { MAIN, MAIN_LOWERED, LIGHTER, LIGHTER_AUTO }

fun enginePill(engine: EngineKind, degraded: Boolean, reason: DowngradeReason): EnginePill = when {
    engine == EngineKind.ECO && (reason == DowngradeReason.THERMAL || reason == DowngradeReason.RUNWAY) -> EnginePill.LIGHTER_AUTO
    engine == EngineKind.ECO -> EnginePill.LIGHTER
    degraded -> EnginePill.MAIN_LOWERED
    else -> EnginePill.MAIN
}
