package app.dinle.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.dinle.ui.common.UiDirection
import app.dinle.ui.reader.paging.PageSlice
import app.dinle.ui.reader.paging.ScrollJumpBackState
import app.dinle.ui.reader.paging.ScrollPageMapper
import app.dinle.ui.reader.paging.pageRowContent

/**
 * v1.5.1 §1: Scroll mode's `‹ x  ───●───  x / y` row: Pages mode's [CompactPageRow] and [GoToPageDialog], fed with
 * the Pages page map ([rememberReaderPages]) and the list's page ([ScrollPageMapper.pageAt]). Scroll mode always
 * shows its chrome, so the row is always the interactive one. Nothing is composed without a page map of at least two
 * pages (§1.3), so there is never a dead `1 / 1` row. The caller keys it per chapter, which closes the dialog.
 *
 * [onJump] is an explicit jump (scrubber release, "Go to page") that may leave `‹ x`; [onReturnToPage] is the `‹ x`
 * link itself. Both are the list's: it scrolls, breaks follow while listening and records the way back.
 */
@Composable
internal fun ScrollPageBand(
    slices: List<PageSlice>?,
    currentPage: Int?,
    jumpBack: ScrollJumpBackState,
    onJump: (Int) -> Unit,
    onReturnToPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Saveable: an open dialog survives rotation, which re-paginates (the row is briefly gone meanwhile).
    var goToOpen by rememberSaveable { mutableStateOf(false) }
    if (slices == null || currentPage == null || !ScrollPageMapper.rowShown(slices)) return
    CompactPageRow(
        content = pageRowContent(chromeVisible = true, currentSlice = currentPage, pageCount = slices.size, pageReturn = jumpBack.pageReturn),
        currentSlice = currentPage,
        maxWidth = PAGE_MAX_WIDTH,
        onJump = onJump,
        onReturnToPage = onReturnToPage,
        onOpenGoTo = { goToOpen = true },
        modifier = modifier,
    )
    if (goToOpen) {
        UiDirection {
            GoToPageDialog(
                currentPage = currentPage,
                pageCount = slices.size,
                onGo = { page ->
                    goToOpen = false
                    onJump(page)
                },
                onDismiss = { goToOpen = false },
            )
        }
    }
}
