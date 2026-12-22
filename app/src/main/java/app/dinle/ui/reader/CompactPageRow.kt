package app.dinle.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dinle.R
import app.dinle.ui.common.UiDirection
import app.dinle.ui.reader.paging.PageRowContent
import app.dinle.ui.reader.paging.PageRowInk
import app.dinle.ui.reader.paging.PageRowPart
import app.dinle.ui.reader.paging.PagerOverlayLayout
import app.dinle.ui.reader.paging.ink
import app.dinle.ui.theme.TABULAR_NUMS

/** The row's sides: with the link's and counter's own 12 dp, their text lines up with the page's 24 dp margins. */
private val ROW_SIDE_PADDING = 12.dp
private val TEXT_TARGET_PADDING = 12.dp
private val SCRUBBER_GAP = 8.dp

/** §14.3: the colour a part of the band is drawn in; the mapping itself ([ink]) is pure and JVM-tested. */
@Composable
@ReadOnlyComposable
internal fun PageRowPart.color(): Color {
    val colors = MaterialTheme.colorScheme
    return when (ink()) {
        PageRowInk.ON_SURFACE_VARIANT -> colors.onSurfaceVariant
        PageRowInk.OUTLINE_VARIANT -> colors.outlineVariant
        PageRowInk.INVERSE_SURFACE -> colors.inverseSurface
        PageRowInk.INVERSE_ON_SURFACE -> colors.inverseOnSurface
    }
}

/**
 * §14.2 / §14.3: the band's content, as an overlay over the band's 48 dp slot (bottom of the page area; the 8 dp above
 * the band are its permitted overhang). No surface and no hairline: it sits on the page colour.
 *
 * Chrome visible: one row, `‹ X` link (optional), the scrubber (flexible width), the `X / Y` counter that opens
 * "Go to page". Chrome hidden: the row is not composed at all; only a passive, centred counter in the same slot, so
 * nothing moves on a toggle.
 *
 * The row runs in the book's direction, but the counter's figures keep the UI's order: they have no letter to go by, so
 * a right-to-left book would turn `5 / 158` into `158 / 5` for a reader whose app is in English.
 */
@Composable
internal fun CompactPageRow(
    content: PageRowContent,
    currentSlice: Int,
    maxWidth: Dp,
    onJump: (Int) -> Unit,
    onReturnToPage: () -> Unit,
    onOpenGoTo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.widthIn(max = maxWidth).fillMaxWidth().height(PagerOverlayLayout.ROW_TOUCH_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (!content.interactive) {
            UiDirection { PassiveCounter(content.page, content.pageCount) }
            return@Box
        }
        Row(
            Modifier.fillMaxSize().padding(horizontal = ROW_SIDE_PADDING),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content.backLinkPage?.let { BackLink(it, onReturnToPage) }
            if (content.scrubber) {
                PageScrubber(
                    currentPage = currentSlice,
                    pageCount = content.pageCount,
                    onJump = onJump,
                    modifier = Modifier.weight(1f).padding(horizontal = SCRUBBER_GAP),
                )
            } else {
                // A one-page chapter: nothing to scrub, the counter keeps its place at the end.
                Spacer(Modifier.weight(1f))
            }
            UiDirection { PageCounter(content.page, content.pageCount, onOpenGoTo) }
        }
    }
}

/** §14.2 `‹ 5`: plain low-emphasis text, a 48 dp target, read as "Back to page 5". */
@Composable
private fun BackLink(page: Int, onClick: () -> Unit) {
    val label = stringResource(R.string.reader_back_to_page, page)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = TEXT_TARGET_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.reader_back_to_page_short, page),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
            color = PageRowPart.BACK_LINK.color(),
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** `5 / 158`, the way into "Go to page" (§13.3): a button read as "Page 5 of 158", with a 48 dp target. */
@Composable
private fun PageCounter(page: Int, count: Int, onClick: () -> Unit) {
    val goTo = stringResource(R.string.reader_go_to_page)
    val pageOf = stringResource(R.string.reader_page_of, page, count)
    Box(
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClickLabel = goTo, onClick = onClick)
            .semantics { contentDescription = pageOf }
            .padding(horizontal = TEXT_TARGET_PADDING),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.reader_page_counter, page, count),
            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
            color = PageRowPart.COUNTER.color(),
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** Chrome hidden: the counter alone, centred, not clickable; TalkBack reads it as "Page 5 of 158". */
@Composable
private fun PassiveCounter(page: Int, count: Int) {
    val pageOf = stringResource(R.string.reader_page_of, page, count)
    Text(
        stringResource(R.string.reader_page_counter, page, count),
        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = TABULAR_NUMS),
        color = PageRowPart.PASSIVE_COUNTER.color(),
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics { contentDescription = pageOf },
    )
}
