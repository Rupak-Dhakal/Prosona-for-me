package app.dinle.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dinle.R
import app.dinle.domain.library.SpineMetrics
import app.dinle.ui.common.COVER_CLOTHS
import app.dinle.ui.common.COVER_CREAM
import app.dinle.ui.common.coverClothIndex
import app.dinle.ui.common.forBookText
import app.dinle.ui.common.screenMargin
import app.dinle.ui.theme.CoverShape
import app.dinle.ui.theme.Literata

private val ROW_HEIGHT = 176.dp
private val SLOT_GAP = 4.dp
private val RULE_HEIGHT = 6.dp
private const val PENDING_ALPHA = 0.5f

/**
 * Spines mode (v1.1 spec §3.5): books stand on shelves, packed into rows by spine width. Tap opens the reader;
 * long press (or the TalkBack action) opens the book's options.
 */
@Composable
fun SpineShelf(
    items: List<LibraryItem>,
    contentPadding: PaddingValues,
    header: (@Composable () -> Unit)?,
    onOpen: (LibraryItem) -> Unit,
    onOptions: (LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val margin = screenMargin()
        val rows = packRows(items, maxWidth - margin * 2)
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (header != null) {
                item(key = "header") { Box(Modifier.padding(horizontal = margin)) { header() } }
            }
            items(rows, key = { row -> row.first().book.id.value }) { row ->
                ShelfRow(row, margin, onOpen, onOptions)
            }
        }
    }
}

/** The touch slot a spine takes on its row: never under 48dp wide, plus a little air. */
private fun slotWidth(item: LibraryItem): Dp {
    val spine = SpineMetrics.of(item.book.id.value, item.estimatedChars, item.book.title)
    return maxOf(spine.widthDp, SpineMetrics.MIN_TOUCH_DP).dp + SLOT_GAP
}

/** Greedy left-to-right packing; a row always takes at least one book, so a very narrow screen still works. */
private fun packRows(items: List<LibraryItem>, width: Dp): List<List<LibraryItem>> {
    val rows = mutableListOf<List<LibraryItem>>()
    var current = mutableListOf<LibraryItem>()
    var used = 0.dp
    items.forEach { item ->
        val slot = slotWidth(item)
        if (current.isNotEmpty() && used + slot > width) {
            rows += current
            current = mutableListOf()
            used = 0.dp
        }
        current += item
        used += slot
    }
    if (current.isNotEmpty()) rows += current
    return rows
}

@Composable
private fun ShelfRow(row: List<LibraryItem>, margin: Dp, onOpen: (LibraryItem) -> Unit, onOptions: (LibraryItem) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = margin).height(ROW_HEIGHT),
            verticalAlignment = Alignment.Bottom,
        ) {
            row.forEach { item ->
                Spine(item, onOpen = { onOpen(item) }, onOptions = { onOptions(item) })
            }
        }
        // The plank the books stand on: decoration only.
        Box(
            Modifier
                .fillMaxWidth()
                .height(RULE_HEIGHT)
                .clearAndSetSemantics {}
                .background(colors.surfaceContainerHighest)
                .drawBehind {
                    drawRect(colors.outlineVariant, size = Size(size.width, 1.dp.toPx()))
                },
        )
    }
}

@Composable
private fun Spine(item: LibraryItem, onOpen: () -> Unit, onOptions: () -> Unit) {
    val book = item.book
    val spine = SpineMetrics.of(book.id.value, item.estimatedChars, book.title)
    val cloth = COVER_CLOTHS[coverClothIndex(book.title, book.author.orEmpty())]
    val description = bookDescription(item)
    val optionsLabel = stringResource(R.string.cd_book_options, book.title)
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    // The touch slot is the full row height and at least 48dp wide; the drawn spine sits centred at its foot.
    Box(
        Modifier
            .width(slotWidth(item))
            .height(ROW_HEIGHT)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                customActions = listOf(CustomAccessibilityAction(optionsLabel) { onOptions(); true })
            }
            .combinedClickable(
                onClickLabel = stringResource(openLabel(item)),
                role = Role.Button,
                onLongClick = onOptions,
                onLongClickLabel = optionsLabel,
                onClick = onOpen,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .width(spine.widthDp.dp)
                .height(ROW_HEIGHT * spine.heightFactor)
                // The description above already names the book; the drawn spine is decoration.
                .clearAndSetSemantics {}
                // v1.3: a pending book stands faded behind a dashed edge (not colour alone): it is not on this phone.
                .then(if (item.epubMissing) Modifier.pendingOutline(outline) else Modifier)
                .alpha(if (item.epubMissing) PENDING_ALPHA else 1f)
                .clip(CoverShape)
                .background(cloth)
                .drawBehind {
                    // Two thin cream bands near head and foot, like stamped cloth.
                    val band = 2.dp.toPx()
                    val inset = 14.dp.toPx()
                    val cream = COVER_CREAM.copy(alpha = 0.35f)
                    drawRect(cream, topLeft = Offset(0f, inset), size = Size(size.width, band))
                    drawRect(cream, topLeft = Offset(0f, size.height - inset - band), size = Size(size.width, band))
                }
                .padding(vertical = 22.dp, horizontal = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                book.title,
                style = LocalTextStyle.current.forBookText(),
                color = COVER_CREAM,
                fontFamily = Literata,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.sideways(),
            )
        }
    }
}

/**
 * Lays text along the spine, reading bottom to top: measured with the spine's length as its width, then turned
 * -90° about its centre. The layout reports the swapped size, so the parent sees an upright box.
 */
private fun Modifier.sideways(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints(maxWidth = constraints.maxHeight, maxHeight = constraints.maxWidth))
    layout(placeable.height, placeable.width) {
        placeable.placeWithLayer(
            x = -(placeable.width - placeable.height) / 2,
            y = (placeable.width - placeable.height) / 2,
        ) { rotationZ = -90f }
    }
}

/** A dashed hairline on a pending spine's edge, drawn outside the fade so it reads at full strength. */
private fun Modifier.pendingOutline(color: Color): Modifier = drawWithContent {
    drawContent()
    val stroke = 1.dp.toPx()
    val dash = 4.dp.toPx()
    drawRoundRect(
        color = color,
        cornerRadius = CornerRadius(6.dp.toPx()), // CoverShape
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
    )
}
