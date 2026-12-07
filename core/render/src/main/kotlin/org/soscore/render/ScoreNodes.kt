package org.soscore.render

import android.content.Context
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.geometry.Offset
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.customview.widget.ExploreByTouchHelper
import kotlin.math.roundToInt
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HitTarget
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

/**
 * The view that holds the score's accessibility nodes, over the whole score. It isn't focusable or clickable itself,
 * so keyboard focus and touches go to the score around it; screen readers find its nodes ([ScoreNodes]) instead.
 */
internal class ScoreNodesView(context: Context) : View(context) {
    val nodes = ScoreNodes(this)

    init {
        ViewCompat.setAccessibilityDelegate(this, nodes)
        // Keyboard focus stays on the score itself, which moves the selection.
        isFocusable = false
        isFocusableInTouchMode = false
    }

    // Compose lists the view holding this one (AndroidView's) as the score node's child. Left to itself, that holder
    // isn't important for accessibility, having nothing to say, so TalkBack, which asks only for important views,
    // gets nothing for it, and never reaches these nodes.
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (parent as? View)?.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // TalkBack's explore by touch arrives as hover events.
    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        nodes.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)
}

/** Everything the nodes say and do, from [ScoreView]: the score as it is now, and the part of it in [reach]. */
internal class NodeContent(
    val layout: ScoreLayout,
    val state: ScoreViewState,
    val selection: Set<ElementRef>,
    val text: SymbolText,
    val onTap: (ScoreTap) -> Unit,
    val cursor: ScoreCursor?,
    val reach: Reach,
    val minTargetPx: Float,
) {
    /** Whether [other] has the same nodes, saying the same: if so, assistive technology needn't be told of a change. */
    fun sameNodes(other: NodeContent?): Boolean = other != null && layout === other.layout &&
        selection == other.selection && reach == other.reach && minTargetPx == other.minTargetPx &&
        cursor?.position == other.cursor?.position && cursor?.description == other.cursor?.description
}

/**
 * The score's symbols as accessibility nodes: one per symbol within [Reach] of the view, placed over it, described in
 * words, in reading order, with its selected state, a click that selects it, a long click that opens its menu, and
 * its custom actions; and before them, Add mode's input cursor and a selected range, each with its own actions. Read
 * a stretch at a time, as a line of a page is: each staff in turn, from its name (a [stretchLabel] if the line's own
 * is out of reach).
 *
 * They're virtual nodes of one view, worked out only when assistive technology asks for them. A Compose node per
 * symbol, as before, made Compose send an event for each one laid out, a few hundred for each page that scrolled
 * into view, more than TalkBack could keep up with while scrolling. Here a change of reach, selection or score
 * sends one event, and scrolling sends none but for that and the focused node's new place.
 *
 * Ids are stable while the layout stays the same: a symbol's is its number through the score, so accessibility focus
 * stays on a symbol as the score scrolls, and a page can hold any number of symbols, as the continuous view's one page
 * holds the whole score's.
 */
internal class ScoreNodes(private val host: View) : ExploreByTouchHelper(host) {
    var content: NodeContent? = null
        set(value) {
            val changed = value?.sameNodes(field) != true
            field = value
            sequence = null
            if (changed) invalidateRoot()
        }

    /** The nodes' ids in reading order, and each one's place in it, worked out when first asked for. */
    private var sequence: Pair<List<Int>, Map<Int, Int>>? = null
        get() = field ?: buildList { listInOrder(this) }.let { it to it.withIndex().associate { (i, id) -> id to i } }
            .also { field = it }

    /** Tells assistive technology where the focused node is now, after scrolling or zooming moved it. */
    fun moved() {
        val focused = accessibilityFocusedVirtualViewId
        if (focused != INVALID_ID) invalidateVirtualView(focused)
    }

    /** The nodes' ids, in reading order, as assistive technology lists them. */
    @VisibleForTesting
    internal fun ids(): List<Int> = buildList { getVisibleVirtualViews(this) }

    /** The node read before node [id], or null for the first. */
    @VisibleForTesting
    internal fun before(id: Int): Int? {
        val (ids, places) = sequence ?: return null
        return places[id]?.let { ids.getOrNull(it - 1) }
    }

    /** The node read after node [id], or null for the last. */
    private fun after(id: Int): Int? {
        val (ids, places) = sequence ?: return null
        return places[id]?.let { ids.getOrNull(it + 1) }
    }

    override fun getVirtualViewAt(x: Float, y: Float): Int {
        val c = content ?: return INVALID_ID
        if (c.node(CURSOR)?.bounds?.contains(x, y) == true) return CURSOR
        if (c.node(RANGE)?.bounds?.contains(x, y) == true) return RANGE
        // What a tap there would select, so exploring by touch finds what tapping does.
        val tap = hitTest(c.layout, c.state, Offset(x, y), c.minTargetPx) ?: return INVALID_ID
        val hit = tap.hit?.takeIf { tap.pageIndex in c.reach.pages } ?: return INVALID_ID
        val index = c.layout.pages[tap.pageIndex].hitTargets.indexOf(hit)
        return if (index < 0) INVALID_ID else c.layout.symbolId(tap.pageIndex, index)
    }

    override fun getVisibleVirtualViews(ids: MutableList<Int>) {
        sequence?.first?.let(ids::addAll)
    }

    private fun listInOrder(ids: MutableList<Int>) {
        val c = content ?: return
        if (c.node(CURSOR) != null) ids += CURSOR
        if (c.node(RANGE) != null) ids += RANGE
        // A page's symbols are kept in reading order, a reminder clef or key where it's drawn, at its line's start;
        // those within reach are read in that order, each staff's from its name.
        for (p in c.reach.pages) {
            val area = c.reach.on(c.layout, p)
            var label = -1
            var named = true
            c.layout.pages[p].hitTargets.forEachIndexed { i, target ->
                val isLabel = target.ref is ElementRef.StaffRef
                if (isLabel) {
                    label = i
                    named = false
                }
                if (!target.bounds.meets(area)) return@forEachIndexed
                if (!named && !isLabel && label >= 0) ids += c.layout.labelId(p, label)
                named = true
                ids += c.layout.symbolId(p, i)
            }
        }
    }

    // ExploreByTouchHelper requires bounds in the parent, from which it works out the bounds on screen.
    @Suppress("DEPRECATION")
    override fun onPopulateNodeForVirtualView(id: Int, info: AccessibilityNodeInfoCompat) {
        val node = content?.node(id)
        if (node == null) {
            // Asked about a node that's gone (its page scrolled away): an empty one, which isn't read.
            info.contentDescription = ""
            info.setBoundsInParent(android.graphics.Rect())
            return
        }
        info.contentDescription = Descriptions.spoken(node.description)
        info.setBoundsInParent(node.bounds.toAndroid())
        info.isHeading = node.heading
        // The reading order, told outright: listing the nodes in order isn't enough, as TalkBack may reorder them by
        // where they are, reading a line's part names, clefs and time signatures out of order.
        before(id)?.let { info.setTraversalAfter(host, it) }
        after(id)?.let { info.setTraversalBefore(host, it) }
        // A state, not `isSelected`, which TalkBack doesn't read on a node without a role.
        if (node.selected) info.stateDescription = "selected"
        // Actions are named as descriptions are, so a sign chosen as "A 4" isn't heard as "uh 4".
        node.click?.let {
            info.isClickable = true
            info.addAction(
                AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_CLICK, Descriptions.spoken(it.label)),
            )
        }
        node.longClick?.let {
            info.isLongClickable = true
            info.addAction(
                AccessibilityActionCompat(AccessibilityNodeInfoCompat.ACTION_LONG_CLICK, Descriptions.spoken(it.label)),
            )
        }
        node.actions.take(CUSTOM_ACTIONS.size).forEachIndexed { i, action ->
            info.addAction(AccessibilityActionCompat(CUSTOM_ACTIONS[i], Descriptions.spoken(action.label)))
        }
    }

    override fun onPerformActionForVirtualView(id: Int, action: Int, arguments: Bundle?): Boolean {
        val node = content?.node(id) ?: return false
        val done = when (action) {
            AccessibilityNodeInfoCompat.ACTION_CLICK -> node.click
            AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> node.longClick
            else -> node.actions.getOrNull(CUSTOM_ACTIONS.indexOf(action))
        } ?: return false
        done.perform()
        return true
    }

    private companion object {
        /** Custom actions' ids: Android's own for the purpose, as Compose uses. */
        val CUSTOM_ACTIONS = listOf(
            androidx.core.R.id.accessibility_custom_action_0, androidx.core.R.id.accessibility_custom_action_1,
            androidx.core.R.id.accessibility_custom_action_2, androidx.core.R.id.accessibility_custom_action_3,
            androidx.core.R.id.accessibility_custom_action_4, androidx.core.R.id.accessibility_custom_action_5,
            androidx.core.R.id.accessibility_custom_action_6, androidx.core.R.id.accessibility_custom_action_7,
            androidx.core.R.id.accessibility_custom_action_8, androidx.core.R.id.accessibility_custom_action_9,
            androidx.core.R.id.accessibility_custom_action_10, androidx.core.R.id.accessibility_custom_action_11,
            androidx.core.R.id.accessibility_custom_action_12, androidx.core.R.id.accessibility_custom_action_13,
            androidx.core.R.id.accessibility_custom_action_14, androidx.core.R.id.accessibility_custom_action_15,
            androidx.core.R.id.accessibility_custom_action_16, androidx.core.R.id.accessibility_custom_action_17,
            androidx.core.R.id.accessibility_custom_action_18, androidx.core.R.id.accessibility_custom_action_19,
            androidx.core.R.id.accessibility_custom_action_20, androidx.core.R.id.accessibility_custom_action_21,
            androidx.core.R.id.accessibility_custom_action_22, androidx.core.R.id.accessibility_custom_action_23,
            androidx.core.R.id.accessibility_custom_action_24, androidx.core.R.id.accessibility_custom_action_25,
            androidx.core.R.id.accessibility_custom_action_26, androidx.core.R.id.accessibility_custom_action_27,
            androidx.core.R.id.accessibility_custom_action_28, androidx.core.R.id.accessibility_custom_action_29,
            androidx.core.R.id.accessibility_custom_action_30, androidx.core.R.id.accessibility_custom_action_31,
        )

        fun Rect.toAndroid() = android.graphics.Rect(
            left.roundToInt(),
            top.roundToInt(),
            right.roundToInt().coerceAtLeast(left.roundToInt() + 1),
            bottom.roundToInt().coerceAtLeast(top.roundToInt() + 1),
        )
    }
}

private const val CURSOR = 1
private const val RANGE = 2
private const val FIRST_SYMBOL = 16

/** The id of symbol [index] on page [page]: after the cursor's and the range's, its number through the score. */
private fun ScoreLayout.symbolId(page: Int, index: Int): Int = FIRST_SYMBOL + targetNumber(page, index)

/** Stretch labels' ids start here, well past any score's symbols. */
private const val FIRST_LABEL = 1 shl 30

/** The id of the [stretchLabel] made from the staff name [index] on page [page]. */
private fun ScoreLayout.labelId(page: Int, index: Int): Int = FIRST_LABEL + targetNumber(page, index)

/** What node [id] says and does, or null if there's no such node now. */
internal fun NodeContent.node(id: Int): ScoreNode? = when (id) {
    CURSOR -> cursor?.let { cursorNode(this, it) }

    RANGE -> (selection.firstOrNull() as? ElementRef.RangeRef)?.let { rangeNode(this, it) }

    in FIRST_LABEL..Int.MAX_VALUE -> layout.targetAt(id - FIRST_LABEL)?.let { (page, index) ->
        if (page in reach.pages) stretchLabel(this, page, index) else null
    }

    else -> symbolNode(this, id)
}

private fun cursorNode(c: NodeContent, cursor: ScoreCursor): ScoreNode? {
    val (page, box) = cursor.bounds(c.layout) ?: return null
    return ScoreNode(
        description = "Input cursor: ${cursor.description}",
        // At least the minimum touch target each way, so it's easy to find by touch with TalkBack.
        bounds = c.state.toScreen(c.layout, page, box).atLeast(c.minTargetPx),
        click = ScoreAction("place ${cursor.placing}", cursor.place),
        actions = cursor.actions,
    )
}

private fun rangeNode(c: NodeContent, range: ElementRef.RangeRef): ScoreNode? {
    val (page, bounds) = c.layout.rangeRects(range).firstOrNull { it.focus }?.let { it.page to it.bounds }
        ?: return null
    val tap = ScoreTap(page, bounds.left, bounds.top, HitTarget(range, bounds))
    return ScoreNode(
        description = "Range, ${c.text.describe(range)}",
        bounds = c.state.toScreen(c.layout, page, bounds),
        selected = true,
        longClick = ScoreAction("open menu") { c.text.menu(tap) },
        actions = c.text.actions(range),
    )
}

private fun symbolNode(c: NodeContent, id: Int): ScoreNode? {
    val (page, index) = c.layout.targetAt(id - FIRST_SYMBOL) ?: return null
    if (page !in c.reach.pages) return null
    val target = c.layout.pages.getOrNull(page)?.hitTargets?.getOrNull(index) ?: return null
    val description = c.text.describe(target.ref)
    val b = target.bounds
    val tap = ScoreTap(page, (b.left + b.right) / 2, (b.top + b.bottom) / 2, target)
    return ScoreNode(
        description = if (c.layout.isReminder(page, index)) "${Descriptions.REMINDER}, $description" else description,
        bounds = c.state.toScreen(c.layout, page, b),
        // Each staff's run starts with its label, so screen-reader users can jump staff by staff.
        heading = target.ref is ElementRef.StaffRef,
        selected = target.ref in c.selection,
        click = ScoreAction("select") { c.onTap(tap) },
        longClick = ScoreAction("open menu") { c.text.menu(tap) },
        actions = c.text.actions(target.ref),
    )
}

/** One node: what it says, where it is on the view, in pixels, and what it does. */
internal class ScoreNode(
    val description: String,
    val bounds: Rect,
    val heading: Boolean = false,
    val selected: Boolean = false,
    val click: ScoreAction? = null,
    val longClick: ScoreAction? = null,
    val actions: List<ScoreAction> = emptyList(),
)
