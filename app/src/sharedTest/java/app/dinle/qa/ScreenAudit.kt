package app.dinle.qa

import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.max
import kotlin.math.min

/**
 * What a person used to look for in a screenshot, read from the semantics tree instead: cut or broken words, controls on
 * top of each other, unlabelled or cramped buttons, and a reading order that runs against the screen's direction.
 * Sizes are unclipped, so the part of a list below the fold is checked as well.
 */
internal object ScreenAudit {
    /** Borders shared on purpose (segmented buttons) and rounding stay under this. */
    private val TOLERANCE = 2.dp
    private val MIN_TARGET = 48.dp

    /** [userText]: a book's own title may be cut with an ellipsis; the app's words may not. */
    fun layout(root: SemanticsNode, density: Density, userText: Set<String> = emptySet(), shrinks: Shrinks? = null): List<String> {
        val nodes = root.flatten()
        return texts(nodes, userText, density, shrinks) + overlaps(nodes, density)
    }

    /** An auto-sized label: down to [minSp], in what [taken] dp leave free of its button. The tree only shows its largest size. */
    class Shrinks(val minSp: Float, val taken: Float)

    private fun texts(nodes: List<SemanticsNode>, userText: Set<String>, density: Density, shrinks: Shrinks?): List<String> = nodes.mapNotNull { node ->
        val result = node.textLayout() ?: return@mapNotNull null
        val text = result.layoutInput.text.text
        when {
            text.isBlank() || text in userText -> null
            shrinks != null -> {
                val button = generateSequence(node.parent) { it.parent }.firstOrNull { it.config.contains(SemanticsActions.OnClick) }
                val room = (button?.size?.width ?: 0) - shrinks.taken * density.density
                val least = result.lineWidth(0) * shrinks.minSp / result.layoutInput.style.fontSize.value
                if (least > room) "text is cut even at ${shrinks.minSp} sp: \"$text\"" else null
            }
            // A line that may not wrap: its whole length against the room it really got.
            !result.layoutInput.softWrap -> if (result.multiParagraph.intrinsics.maxIntrinsicWidth > node.size.width + 1) "text is cut: \"$text\"" else null
            result.isCut() -> "text is cut: \"$text\""
            result.isTallerThanItsBox() -> "text is taller than its box, its lowest strokes are cut: \"$text\" (${result.multiParagraph.height.toInt()} px in ${result.size.height})"
            else -> brokenWord(result)?.let { "word broken across lines: \"$it\" in \"$text\"" }
        }
    }

    /**
     * `hasVisualOverflow`, confirmed on the lines: it is also true for a text that sits whole in a box narrower than the
     * room it was offered, because Compose then compares the box with that room.
     */
    private fun TextLayoutResult.isCut(): Boolean = hasVisualOverflow &&
        (multiParagraph.didExceedMaxLines || (0 until lineCount).any { isLineEllipsized(it) || lineWidth(it) > size.width + 1 })

    private fun TextLayoutResult.isTallerThanItsBox(): Boolean = hasVisualOverflow && multiParagraph.height > size.height + 1

    private fun TextLayoutResult.lineWidth(line: Int): Float = getLineRight(line) - getLineLeft(line)

    /** Android breaks inside a word when the word alone is wider than its line. */
    private fun brokenWord(result: TextLayoutResult): String? {
        val text = result.layoutInput.text.text
        for (line in 0 until result.lineCount - 1) {
            val end = result.getLineEnd(line)
            if (end !in 1 until text.length) continue
            if (text[end - 1].inWord() && text[end].inWord()) {
                val from = (end - 1 downTo 0).firstOrNull { !text[it].inWord() }?.plus(1) ?: 0
                val to = (end until text.length).firstOrNull { !text[it].inWord() } ?: text.length
                return text.substring(from, end) + "|" + text.substring(end, to)
            }
        }
        return null
    }

    private fun Char.inWord(): Boolean = isLetterOrDigit() || Character.getType(this).toByte() in MARKS

    private val MARKS = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK)

    private fun overlaps(nodes: List<SemanticsNode>, density: Density): List<String> {
        val slack = with(density) { TOLERANCE.toPx() }
        val content = nodes.filter { it.isContent() && it.size.width > 0 && it.size.height > 0 && !it.isBackdrop() }
        return pairs(content).mapNotNull { (a, b) ->
            val hit = a.bounds().overlap(b.bounds())
            if (hit.width > slack && hit.height > slack) "overlap: ${a.label()} and ${b.label()} by ${hit.width.toInt()}x${hit.height.toInt()} px" else null
        }
    }

    /** [root] from the merged tree, the one TalkBack reads. */
    fun accessibility(root: SemanticsNode, density: Density, rtl: Boolean, alwaysLtr: Set<String> = emptySet()): List<String> {
        val controls = root.flatten().filter { it.isControl() && it.size.width > 0 && !it.isBackdrop() }
        val unlabelled = controls.filter { it.spokenLabel().isBlank() }.map { "control without a label: ${it.bounds()}" }
        val target = with(density) { MIN_TARGET.toPx() }
        val slack = with(density) { TOLERANCE.toPx() }
        // Compose widens every touch area to 48dp by itself, so the size alone always passes. What can be lost is the room
        // for it: two widened areas that overlap leave one of the controls less than 48dp.
        val cramped = pairs(controls).mapNotNull { (a, b) ->
            val hit = a.bounds().atLeast(target).overlap(b.bounds().atLeast(target))
            if (hit.width > slack && hit.height > slack) "touch targets under 48dp: ${a.label()} and ${b.label()}" else null
        }
        // Below the fold a list has no order yet: TalkBack scrolls first.
        val onScreen = controls.filter { it.boundsInWindow.width > 0 && it.boundsInWindow.height > 0 }
        val spoken = spokenOrder(onScreen)
        val missed = (onScreen - spoken.toSet()).map { "TalkBack cannot reach ${it.label()}" }
        val order = missed + spoken.zipWithNext().mapNotNull { (a, b) ->
            val (p, q) = a.bounds() to b.bounds()
            val sameRow = min(p.bottom, q.bottom) - max(p.top, q.top) > min(p.height, q.height) / 2
            // The transport looks the same in every UI, so either way through it makes sense.
            val fixed = a.spokenLabel() in alwaysLtr && b.spokenLabel() in alwaysLtr
            when {
                fixed -> null
                sameRow && (p.center.x < q.center.x) == rtl -> "read against the screen's direction: ${a.label()} then ${b.label()}"
                !sameRow && q.bottom <= p.top -> "read upwards: ${a.label()} then ${b.label()}"
                else -> null
            }
        }
        return unlabelled + cramped + order
    }

    /** The controls in the order Compose hands them to TalkBack, read from its own accessibility nodes. */
    @OptIn(ExperimentalComposeUiApi::class)
    private fun spokenOrder(controls: List<SemanticsNode>): List<SemanticsNode> {
        val root = controls.firstOrNull()?.root as? ViewRootForTest ?: return emptyList()
        val next = HashMap<Int, Int>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            root.forceAccessibilityForTesting(true)
            val provider = root.view.accessibilityNodeProvider
            val ids = ArrayDeque(listOf(AccessibilityNodeProvider.HOST_VIEW_ID) + generateSequence(controls.first()) { it.parent }.last().flatten().map { it.id })
            for (id in ids) {
                val info = provider.createAccessibilityNodeInfo(id) ?: continue
                provider.addExtraDataToAccessibilityNodeInfo(id, info, BEFORE, null)
                if (info.extras.containsKey(BEFORE)) next[id] = info.extras.getInt(BEFORE)
            }
        }
        val byId = controls.associateBy { it.id }
        val start = (next.keys - next.values.toSet()).firstOrNull() ?: return emptyList()
        return generateSequence(start) { next[it] }.take(next.size + 1).mapNotNull { byId[it] }.toList()
    }

    /** Compose's own test hook: the node that TalkBack reads after this one. */
    private const val BEFORE = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"

    /** The horizontal order of [labels] on screen must be [expected], left to right. */
    fun order(root: SemanticsNode, expected: List<String>): List<String> {
        val centers = expected.map { label ->
            val node = root.flatten().firstOrNull { it.spokenLabel() == label } ?: return listOf("not on screen: \"$label\"")
            node.bounds().center.x
        }
        return if (centers.zipWithNext().all { (a, b) -> a < b }) emptyList() else listOf("not mirrored as expected: $expected at $centers")
    }

    fun SemanticsNode.flatten(): List<SemanticsNode> = listOf(this) + children.flatMap { it.flatten() }

    fun SemanticsNode.textLayout(): TextLayoutResult? {
        val out = ArrayList<TextLayoutResult>()
        config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
        return out.firstOrNull()
    }

    fun SemanticsNode.spokenLabel(): String {
        val described = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val text = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val typed = listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text)
        return described.ifEmpty { text + typed }.joinToString(" ").trim()
    }

    fun SemanticsNode.bounds(): Rect = Rect(positionInRoot, size.toSize())

    /** A sheet's scrim: the whole window behind it closes the sheet. */
    private fun SemanticsNode.isBackdrop(): Boolean {
        val window = generateSequence(this) { it.parent }.last().size
        return config.contains(SemanticsActions.OnClick) && size.width >= window.width && size.height >= window.height * 0.9f
    }

    private fun SemanticsNode.isControl(): Boolean = config.contains(SemanticsActions.OnClick) && !config.contains(SemanticsProperties.Disabled)

    // A spinner is drawn around its button on purpose.
    private fun SemanticsNode.isContent(): Boolean = !config.contains(SemanticsProperties.ProgressBarRangeInfo) &&
        (config.contains(SemanticsProperties.Text) || config.contains(SemanticsProperties.ContentDescription) || config.contains(SemanticsActions.OnClick))

    private fun SemanticsNode.label(): String = "\"" + flatten().firstNotNullOfOrNull { n -> n.spokenLabel().ifBlank { null } }.orEmpty().take(60) + "\""

    private fun SemanticsNode.hasAncestor(other: SemanticsNode): Boolean = generateSequence(parent) { it.parent }.any { it.id == other.id }

    private fun pairs(nodes: List<SemanticsNode>): List<Pair<SemanticsNode, SemanticsNode>> = nodes.flatMapIndexed { i, a ->
        nodes.drop(i + 1).filter { b -> !a.hasAncestor(b) && !b.hasAncestor(a) }.map { a to it }
    }

    private fun Rect.overlap(other: Rect): Rect = Rect(max(left, other.left), max(top, other.top), min(right, other.right), min(bottom, other.bottom))

    private fun Rect.atLeast(side: Float): Rect {
        val dx = max(0f, side - width) / 2
        val dy = max(0f, side - height) / 2
        return Rect(left - dx, top - dy, right + dx, bottom + dy)
    }
}
