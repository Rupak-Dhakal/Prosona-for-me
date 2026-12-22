package app.dinle.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import app.dinle.core.language.LanguageProfile
import app.dinle.core.model.BookLanguage

/*
 * The three directions of the app, each set in one place:
 *  - the UI's, which Android derives from the app language: every screen, sheet and dialog;
 *  - the book's, from its language: the reader canvas (pages, taps, margins, page scrubber) and the cover's cloth;
 *  - time's, always left to right: the transport and the progress of what is heard.
 */

/** Books in this language read right to left (never derived from the UI language). */
val BookLanguage.isRtl: Boolean get() = LanguageProfile.of(this).isRtl

/** The app UI's direction, kept for [UiDirection] while a [BookDirection] is in force around it. */
private val LocalUiLayoutDirection: ProvidableCompositionLocal<LayoutDirection?> = staticCompositionLocalOf { null }

/** Lays [content] out in the book's reading direction, independent of the app UI's. */
@Composable
fun BookDirection(isRtl: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalUiLayoutDirection provides (LocalUiLayoutDirection.current ?: LocalLayoutDirection.current),
        LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
        content = content,
    )
}

/** Back to the app UI's direction inside a [BookDirection]: a dialog or a chip that only floats over the pages. */
@Composable
fun UiDirection(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalLayoutDirection provides (LocalUiLayoutDirection.current ?: LocalLayoutDirection.current),
        content = content,
    )
}

/**
 * Material's bidirectionality rule for media: playback controls and the progress of time are never mirrored, because
 * they show the direction of the tape, not of the text. So previous stays on the left with its unmirrored icon, and
 * progress fills from the left, in every UI and for every book.
 */
@Composable
fun MediaDirection(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/**
 * TalkBack reads what is inside in this place's own direction. Compose sorts each traversal group by the direction of
 * the group's node, and the root of every window stays left to right whatever the language, so an Arabic row without a
 * group of its own was read backwards. Material's `Surface` does not help: it only sets the retired `isContainer`.
 * One at the top of each window ([app.dinle.ui.theme.DinleTheme], every dialog; `ModalBottomSheet` brings its own) and
 * one wherever the direction changes inside it.
 */
fun Modifier.readInLayoutDirection(): Modifier = semantics { isTraversalGroup = true }

/**
 * A book's own words (title, sentence) in the app's chrome: the order of the words and their punctuation follows the
 * text itself, while the lines still hang on the UI's start edge, so a list of mixed titles keeps one margin.
 */
@Composable
@ReadOnlyComposable
fun TextStyle.forBookText(): TextStyle = forBookText(LocalLayoutDirection.current)

internal fun TextStyle.forBookText(ui: LayoutDirection): TextStyle = copy(
    textDirection = TextDirection.Content,
    textAlign = if (ui == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
)

/** The app's own words on the reader canvas: hung on the book's edge, but ordered by their own language. */
internal fun TextStyle.forUiTextOnPage(): TextStyle = copy(textDirection = TextDirection.Content)

/**
 * A bare number with a sign ("1.2×"): without a letter to go by, an RTL line would move the sign to the left. For a
 * label as wide as its text only: in a wider one the figure would also start from the left.
 */
internal fun TextStyle.forFigures(): TextStyle = copy(textDirection = TextDirection.Ltr)

/** The filled part of a drawn progress bar as absolute x, [fraction] of [width] from the start edge. */
internal fun progressSpan(fraction: Float, width: Float, direction: LayoutDirection): ClosedFloatingPointRange<Float> {
    val filled = width * (if (fraction.isNaN()) 0f else fraction.coerceIn(0f, 1f))
    return if (direction == LayoutDirection.Rtl) (width - filled)..width else 0f..filled
}
