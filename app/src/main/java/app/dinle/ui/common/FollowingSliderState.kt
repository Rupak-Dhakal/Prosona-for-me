package app.dinle.ui.common

import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * The state behind every value-driven [androidx.compose.material3.Slider]: Material 3 1.5.0 deprecated the
 * `Slider(value, …)` overload, and this is that overload's own body, so behaviour stays identical. The state is
 * rebuilt only when [steps] or [valueRange] change and follows [value] on every recomposition, so a slider bound to a
 * `remember(saved)` draft still jumps to an outside change. `rememberSliderState` (the deprecation's suggested
 * replacement) is saveable and seeds the value once, which would stop the thumb following the draft.
 */
@Composable
internal fun rememberFollowingSliderState(
    value: Float,
    steps: Int,
    valueRange: ClosedFloatingPointRange<Float>,
): SliderState {
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    state.value = value
    return state
}
