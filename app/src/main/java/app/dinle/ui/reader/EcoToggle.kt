package app.dinle.ui.reader

import app.dinle.core.tts.EngineKind

/**
 * v1.6.1: the listen bar's one-tap Eco switch. [on] while the reader's engine (playback's, else the saved choice) is
 * Eco. It only ever moves the engine: Eco already reads every sentence in one voice (CastPlanner plans QUALITY only),
 * so turning it on gives single-voice Eco without writing the book's voice mode or cast, and turning it off brings
 * that cast straight back with Quality.
 */
data class EcoToggleState(val on: Boolean)

object EcoToggle {
    /**
     * Null (no switch drawn) unless the book's language has both a Quality and an Eco voice installed: with only one
     * there is nothing to switch to, and the Listening sheet's engine row still says why.
     */
    fun state(engine: EngineKind, qualityInstalled: Boolean, ecoInstalled: Boolean): EcoToggleState? =
        if (qualityInstalled && ecoInstalled) EcoToggleState(on = engine == EngineKind.ECO) else null

    /** The engine one tap leads to from [engine]. */
    fun next(engine: EngineKind): EngineKind = when (engine) {
        EngineKind.ECO -> EngineKind.QUALITY
        EngineKind.QUALITY -> EngineKind.ECO
    }
}
