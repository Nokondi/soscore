package org.soscore.render

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import kotlin.math.roundToInt
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HitTarget
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

/**
 * Draws a [ScoreLayout] as a vertical stack of pages.
 *
 * Touch: pinch to zoom, drag to scroll, double-tap to fit the page width, tap to report a [ScoreTap].
 * Keyboard (while focused): `Ctrl` + `=`/`-` zoom, `Ctrl+0` fits the width. Callers add their own key
 * handling (such as moving the selection) through [modifier].
 * Accessibility: every symbol on visible pages is an accessibility node described by [describe], in reading
 * order, with its selected state, a click action, and the custom [actions] for it, and the view supports
 * accessibility scroll actions.
 * The view scrolls to keep the first selected symbol on screen, and Add mode's input [cursor], drawn when there is
 * one, which assistive technology finds first, with its own actions.
 */
@Composable
fun ScoreView(
    layout: ScoreLayout,
    describe: (ElementRef) -> String,
    modifier: Modifier = Modifier,
    state: ScoreViewState = rememberScoreViewState(),
    selection: Set<ElementRef> = emptySet(),
    colors: ScoreColors = ScoreColors(),
    onTap: (ScoreTap) -> Unit = {},
    actions: (ElementRef) -> List<ScoreAction> = { emptyList() },
    cursor: ScoreCursor? = null,
    placing: Placing? = null,
    dragging: SymbolDragging? = null,
    onMenu: (ScoreTap) -> Unit = {},
    flagged: List<ElementRef.RangeRef> = emptyList(),
    ranging: RangeDragging? = null,
) {
    val context = LocalContext.current
    val paints = remember(context) { ScorePaints(ResourcesCompat.getFont(context, R.font.bravura)!!) }
    val graphics = LocalGraphicsContext.current
    val layers = remember(graphics) { PartLayers(graphics) }
    DisposableEffect(layers) { onDispose { layers.release() } }
    val overlays = remember(layout, selection, flagged) { Overlays.of(layout, selection, flagged) }
    val look = remember(selection, colors, paints, overlays) { ScoreLook(selection, colors, paints, overlays) }
    val currentLayout by rememberUpdatedState(layout)
    val currentOnTap by rememberUpdatedState(onTap)
    var focused by remember { mutableStateOf(false) }
    val keyboardMode = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val minTargetPx by rememberUpdatedState(minTouchTargetPx())
    val currentPlacing by rememberUpdatedState(placing)
    val currentDragging by rememberUpdatedState(dragging)
    val currentRanging by rememberUpdatedState(ranging)
    val currentOnMenu by rememberUpdatedState(onMenu)
    val dragOwner = remember { DragOwner() }
    var ghost by remember { mutableStateOf<Ghost?>(null) }
    LaunchedEffect(placing == null) { if (placing == null) ghost = null }

    KeepInView(layout, state, selection, cursor)

    Box(
        modifier
            // The pages scroll under whatever is around the view, such as notices above it, not over it.
            .clipToBounds()
            .onSizeChanged { size ->
                val first = state.viewSize == IntSize.Zero
                state.viewSize = size
                if (first || state.scale == 0f) state.fitWidth(currentLayout)
            }
            .onKeyEvent { event -> event.type == KeyEventType.KeyDown && handleZoomKey(event, state, currentLayout) }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .scoreSemantics(state, layout)
            .panAndZoom(state, dragOwner) { currentPlacing != null }
            .taps(state, { currentLayout }, { minTargetPx }, { currentOnTap(it) }, { currentOnMenu(it) }) {
                currentPlacing != null
            }
            .symbolDrags(state, { currentLayout }, { minTargetPx }, dragOwner, { currentDragging }) { ghost = it }
            .rangeDrags(state, { currentLayout }, { minTargetPx }, dragOwner) { currentRanging }
            .placing(state, { currentLayout }, { currentPlacing }) { ghost = it },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (state.scale == 0f) return@Canvas
            drawScore(layout, state, look, layers)
            cursor?.let { drawCursor(layout, state, it, colors) }
            ghost?.let { drawGhost(layout, state, it, colors) }
            if (focused && keyboardMode) drawFocusRing(colors)
        }
        // A screen reader's long click opens the symbol's menu by the symbol, as a long press does.
        val menuAt: (ScoreTap) -> Unit = { tap ->
            val r = state.toScreen(layout, tap.pageIndex, Rect(tap.x, tap.y, tap.x, tap.y))
            onMenu(tap.copy(screen = Offset(r.left, r.top)))
        }
        AccessibilityNodes(layout, state, selection, SymbolText(describe, actions, menuAt), onTap, cursor)
    }
}

/**
 * Scrolls to keep the input [cursor], and the first selected symbol, on screen as they move, and tells [state] where
 * zooming should stay put: on the cursor in Add mode, on the selection in Edit mode.
 */
@Composable
private fun KeepInView(layout: ScoreLayout, state: ScoreViewState, selection: Set<ElementRef>, cursor: ScoreCursor?) {
    val currentLayout by rememberUpdatedState(layout)
    val currentSelection by rememberUpdatedState(selection)
    val currentCursor by rememberUpdatedState(cursor)
    SideEffect {
        state.selectionCenter = {
            (currentCursor?.bounds(currentLayout) ?: currentSelection.firstOrNull()?.let(currentLayout::locate))
                ?.let { (page, bounds) -> state.toScreen(currentLayout, page, bounds) }
                ?.let { Offset(it.centerX, it.centerY) }
                ?.takeIf { it.x in 0f..state.viewSize.width.toFloat() && it.y in 0f..state.viewSize.height.toFloat() }
        }
    }

    LaunchedEffect(cursor?.position, layout) {
        val (page, bounds) = cursor?.bounds(layout) ?: return@LaunchedEffect
        state.bringIntoView(layout, page, bounds)
    }

    LaunchedEffect(selection, layout) {
        val ref = selection.firstOrNull() ?: return@LaunchedEffect
        val (page, bounds) = layout.locate(ref) ?: return@LaunchedEffect
        state.bringIntoView(layout, page, bounds)
    }
}

/**
 * Whether any accessibility service is on, such as TalkBack, Switch Access or Voice Access, updated as they're
 * turned on and off.
 */
@Composable
private fun rememberAccessibilityServiceOn(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java) ?: return true
    var on by remember { mutableStateOf(manager.isEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityStateChangeListener { on = it }
        manager.addAccessibilityStateChangeListener(listener)
        on = manager.isEnabled
        onDispose { manager.removeAccessibilityStateChangeListener(listener) }
    }
    return on
}

/** The platform's minimum touch target (48dp), in pixels on this screen. */
@Composable
internal fun minTouchTargetPx(): Float {
    val size = LocalViewConfiguration.current.minimumTouchTargetSize
    return with(LocalDensity.current) { minOf(size.width, size.height).toPx() }
}

private fun handleZoomKey(
    event: androidx.compose.ui.input.key.KeyEvent,
    state: ScoreViewState,
    layout: ScoreLayout,
): Boolean {
    if (!event.isCtrlPressed) return false
    when (event.key) {
        Key.Equals, Key.Plus, Key.NumPadAdd -> state.zoomIn()
        Key.Minus, Key.NumPadSubtract -> state.zoomOut()
        Key.Zero, Key.NumPad0 -> state.fitWidth(layout)
        else -> return false
    }
    return true
}

/**
 * Names the view and lets screen readers and switch devices scroll it up, down, and (once zoomed wider than
 * the view) left and right.
 */
private fun Modifier.scoreSemantics(state: ScoreViewState, layout: ScoreLayout): Modifier = semantics {
    contentDescription = "Sheet music"
    isTraversalGroup = true
    horizontalScrollAxisRange = ScrollAxisRange(
        value = { state.horizontalScroll(layout).value },
        maxValue = { state.horizontalScroll(layout).max },
    )
    verticalScrollAxisRange = ScrollAxisRange(
        value = { state.verticalScroll(layout).value },
        maxValue = { state.verticalScroll(layout).max },
    )
    scrollBy { x, y -> state.accessibilityScrollBy(layout, Offset(x, y)) }
}

/**
 * One invisible accessibility node per symbol on the visible pages, placed over the symbol, so TalkBack
 * can explore the score by touch or swipe through it in reading order. They carry no pointer input,
 * so touches still reach the view's own gesture handling.
 */
@Composable
private fun AccessibilityNodes(
    layout: ScoreLayout,
    state: ScoreViewState,
    selection: Set<ElementRef>,
    text: SymbolText,
    onTap: (ScoreTap) -> Unit,
    cursor: ScoreCursor?,
) {
    // The nodes are only for assistive technology, and keeping hundreds of them in place costs scrolling
    // smoothness, so they're there while an accessibility service is on. They appear as soon as one starts.
    if (!rememberAccessibilityServiceOn()) return
    val visiblePages by remember(layout) {
        derivedStateOf {
            if (state.scale == 0f) return@derivedStateOf emptyList()
            layout.pages.indices.filter { i ->
                val top = state.offset.y + pageTop(layout, i) * state.scale
                top < state.viewSize.height && top + layout.pages[i].height * state.scale > 0f
            }
        }
    }
    val order = remember(layout) { layout.navigationOrder.withIndex().associate { (i, ref) -> ref to i } }

    for (pageIndex in visiblePages) {
        val page = layout.pages[pageIndex]
        // Each page's symbols sit in one node that moves as the view scrolls, placed within it in page
        // coordinates: scrolling moves one node per page rather than every symbol, which keeps it smooth.
        key(pageIndex) {
            Box(Modifier.placeAt { state.toScreen(layout, pageIndex, Rect(0f, 0f, page.width, page.height)) }) {
                PageNodes(page.hitTargets, pageIndex, state, selection, text, order, onTap)
            }
        }
    }
    // After the pages, so it's on top of them: assistive technology leaves out what later nodes cover, and each
    // page's node covers the whole page. Its traversal index still puts it first in the reading order.
    cursor?.let { CursorNode(layout, state, it) }
    (selection.firstOrNull() as? ElementRef.RangeRef)?.let { RangeNode(layout, state, it, text) }
}

/** The accessibility nodes of one page's symbols, placed relative to the page. */
@Composable
private fun PageNodes(
    targets: List<HitTarget>,
    pageIndex: Int,
    state: ScoreViewState,
    selection: Set<ElementRef>,
    text: SymbolText,
    order: Map<ElementRef, Int>,
    onTap: (ScoreTap) -> Unit,
) {
    targets.forEachIndexed { i, target ->
        key(i) {
            val tap = ScoreTap(pageIndex, target.bounds.centerX, target.bounds.centerY, target)
            SymbolNode(
                bounds = { target.bounds.scaled(state.scale) },
                description = { text.describe(target.ref) },
                actions = { text.actions(target.ref) },
                selected = target.ref in selection,
                order = order[target.ref] ?: Int.MAX_VALUE,
                // Each staff's run starts with its label, so screen-reader users can jump staff by staff.
                heading = target.ref is ElementRef.StaffRef,
                onClick = { onTap(tap) },
                onLongClick = { text.menu(tap) },
            )
        }
    }
}

@Composable
internal fun SymbolNode(
    bounds: () -> Rect,
    description: () -> String,
    actions: () -> List<ScoreAction>,
    selected: Boolean,
    order: Int,
    heading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        Modifier
            .placeAt(bounds)
            .semantics {
                // Worked out when assistive technology asks, not for every symbol that scrolls into view.
                contentDescription = Descriptions.spoken(description())
                if (heading) heading()
                // Not `selected`: without a role, Compose reports that as "checked" / "not checked".
                if (selected) stateDescription = "selected"
                traversalIndex = order.toFloat()
                onClick(label = "select") {
                    onClick()
                    true
                }
                onLongClick(label = "open menu") {
                    onLongClick()
                    true
                }
                customActions = actions().map {
                    CustomAccessibilityAction(it.label) {
                        it.perform()
                        true
                    }
                }
            },
    )
}

/** What a symbol's accessibility node says ([describe]) and offers ([actions]), by its reference. */
internal class SymbolText(
    val describe: (ElementRef) -> String,
    val actions: (ElementRef) -> List<ScoreAction>,
    val menu: (ScoreTap) -> Unit,
)

/** Sizes and positions this node to [bounds] (in pixels) on every layout pass, without recomposing. */
internal fun Modifier.placeAt(bounds: () -> Rect): Modifier = layout { measurable, _ ->
    val r = bounds()
    val placeable = measurable.measure(
        Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)),
    )
    layout(0, 0) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
}

private fun Rect.scaled(by: Float): Rect = Rect(left * by, top * by, right * by, bottom * by)

private val Rect.centerX: Float get() = (left + right) / 2
private val Rect.centerY: Float get() = (top + bottom) / 2
