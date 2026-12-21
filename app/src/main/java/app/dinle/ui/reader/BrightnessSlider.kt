package app.dinle.ui.reader

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.data.Settings
import app.dinle.ui.reader.paging.ScrubberGeometry
import app.dinle.ui.theme.LocalPalette

/** One arrow key press moves the brightness by 5 percentage points. */
private const val KEY_STEP: Float = 0.05f

/**
 * v1.5.1 §2.4: keeps the strip's sun button on the manual face while a slider touch that turns auto off is landing.
 * [touching] lasts the touch; [awaiting] lasts until the next settings value arrives, because the write is
 * asynchronous (DataStore) and a quick tap would otherwise flash the auto face for a frame after the release.
 */
@Stable
internal class ManualHold {
    var touching: Boolean by mutableStateOf(false)
    var awaiting: Boolean by mutableStateOf(false)
    val held: Boolean get() = touching || awaiting
}

/**
 * v1.5.1 §2.2: the brightness slider: a 2 dp ember track and a plain round ember thumb drawn in one [Canvas], both on
 * the 48 dp box's centre line ([ScrubberGeometry.centreY]). The sun is the strip's leftmost button, not the thumb.
 *
 * The value is a local draft written straight to the reader window, so the screen follows the finger frame by frame.
 * Settings get a write on the first touch while auto is on (auto off and the value in the palette's slot at once,
 * §2.4, with [hold] keeping the sun button on its manual face meanwhile) and one on release; writing per drag step
 * would mean a file write per frame for a value only the release needs. The semantics stay a slider's: description,
 * `N %`, and TalkBack's adjust and the arrow keys move it.
 */
@Composable
internal fun BrightnessSlider(
    settings: Settings,
    onUpdate: ((Settings) -> Settings) -> Unit,
    hold: ManualHold,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val palette = LocalPalette.current
    val window = LocalActivity.current?.window
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val stored = BrightnessControls.sliderValue(settings, palette)
    var draft by remember { mutableFloatStateOf(stored) }
    // An outside change (a commit landing, a theme switch to the other slot, a restore) moves the thumb, unless the
    // finger holds it.
    LaunchedEffect(stored) { if (!hold.touching) draft = stored }
    val auto by rememberUpdatedState(settings.brightnessAuto)
    val update by rememberUpdatedState(onUpdate)
    val currentPalette by rememberUpdatedState(palette)

    // Moves the draft and the window together; the value never goes below the floor.
    val preview: (Float) -> Unit = { value: Float ->
        draft = ReaderBrightness.clamp(value, draft)
        window?.applyReaderBrightness(draft)
    }
    val commit = { value: Float -> update { BrightnessControls.onSliderTouch(it, currentPalette, value) } }

    val description = stringResource(R.string.cd_brightness_slider)
    val percent = stringResource(R.string.percent_value, BrightnessControls.percent(draft))
    val activeTrack = colors.primary
    val inactiveTrack = colors.surfaceContainerHighest
    val thumbColor = colors.primary

    Canvas(
        modifier
            .fillMaxWidth()
            .height(BrightnessControls.SLIDER_TOUCH_HEIGHT_DP.dp)
            .pointerInput(rtl) {
                val thumbPx = BrightnessControls.SLIDER_THUMB_DP.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val width = size.width.toFloat()
                    val at = { x: Float -> BrightnessControls.valueAt(ScrubberGeometry.fractionAt(x, width, thumbPx, rtl)) }
                    hold.touching = true
                    // Like a slider, the press itself moves the thumb under the finger.
                    preview(at(down.position.x))
                    // §2.4: a touch while auto is on turns auto off now and stores the level, not only at release.
                    if (auto) {
                        hold.awaiting = true
                        commit(draft)
                    }
                    drag(down.id) { change ->
                        preview(at(change.position.x))
                        change.consume()
                    }
                    commit(draft)
                    hold.touching = false
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = when (event.key) {
                    Key.DirectionRight -> if (rtl) -KEY_STEP else KEY_STEP
                    Key.DirectionLeft -> if (rtl) KEY_STEP else -KEY_STEP
                    else -> return@onKeyEvent false
                }
                preview(draft + step)
                commit(draft)
                true
            }
            .focusable()
            .semantics {
                contentDescription = description
                stateDescription = percent
                progressBarRangeInfo = ProgressBarRangeInfo(draft, BrightnessControls.SLIDER_RANGE)
                setProgress { value ->
                    preview(value)
                    commit(draft)
                    true
                }
            },
    ) {
        val y = ScrubberGeometry.centreY(size.height)
        val thumbPx = BrightnessControls.SLIDER_THUMB_DP.dp.toPx()
        val trackPx = BrightnessControls.SLIDER_TRACK_DP.dp.toPx()
        val fraction = BrightnessControls.fractionOf(draft)
        val (start, end) = ScrubberGeometry.trackSpan(size.width, thumbPx)
        drawLine(inactiveTrack, Offset(start, y), Offset(end, y), trackPx, StrokeCap.Round)
        val (from, to) = ScrubberGeometry.activeSpan(fraction, size.width, thumbPx, rtl)
        if (to > from) drawLine(activeTrack, Offset(from, y), Offset(to, y), trackPx, StrokeCap.Round)
        drawCircle(thumbColor, radius = thumbPx / 2f, center = Offset(ScrubberGeometry.thumbCentreX(fraction, size.width, thumbPx, rtl), y))
    }
}
