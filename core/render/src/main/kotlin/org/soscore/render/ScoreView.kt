package org.soscore.render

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import org.soscore.layout.ElementRef
import org.soscore.layout.RangeRect
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

/**
 * Draws a [ScoreLayout] as a vertical stack of pages.
 *
 * Touch: pinch to zoom, drag to scroll, double-tap to fit (see [ScoreViewState.fit]), tap to report a [ScoreTap].
 * Keyboard (while focused): `Ctrl` + `=`/`-` zoom, `Ctrl+0` fits. Callers add their own key handling (such as moving
 * the selection) through [modifier].
 * Accessibility: every symbol on visible pages is an accessibility node described by [describe], in reading
 * order, with its selected state, a click action, and the custom [actions] for it, and the view supports
 * accessibility scroll actions.
 * The view scrolls to keep the first selected symbol on screen, and Add mode's input [cursor]. The cursor is drawn
 * only while the score has keyboard focus, where typed notes go; assistive technology finds it first whenever there
 * is one, with its own actions.
 * While the score plays, the measure [playing] is outlined, and the view follows it until it's scrolled, zoomed or
 * its selection moved by hand.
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
    playing: ElementRef.RangeRef? = null,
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
    val playingRects = remember(layout, playing) { playing?.let(layout::rangeRects).orEmpty() }
    Follow(layout, state, playingRects, selection)

    Box(
        modifier
            // The pages scroll under whatever is around the view, such as notices above it, not over it.
            .clipToBounds()
            .onSizeChanged { size ->
                val first = state.viewSize == IntSize.Zero
                state.viewSize = size
                if (first || state.scale == 0f) state.fit(currentLayout)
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
            drawPlaying(layout, state, playingRects, colors)
            ghost?.let { drawGhost(layout, state, it, colors) }
            // The cursor is where typed notes go, so it's drawn with the focus ring: while the keys go to the score.
            if (focused && keyboardMode) {
                cursor?.let { drawCursor(layout, state, it, colors) }
                drawFocusRing(colors)
            }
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
 * Follows the music: scrolls to show the measure [playing] ([ScoreViewState.follow]) each time it changes, from when
 * playing starts until the view is moved by hand or the [selection] changes, so it doesn't pull the view back from
 * where someone has gone to look. Starting again follows again.
 */
@Composable
private fun Follow(layout: ScoreLayout, state: ScoreViewState, playing: List<RangeRect>, selection: Set<ElementRef>) {
    val active = playing.isNotEmpty()
    val movesAtStart = remember(active) { state.handMoves }
    val seen = remember { arrayOf(selection) }
    SideEffect {
        if (seen[0] != selection) {
            seen[0] = selection
            if (active) state.handMoves++
        }
    }
    LaunchedEffect(playing) {
        val rect = playing.firstOrNull() ?: return@LaunchedEffect
        if (state.handMoves == movesAtStart) state.follow(layout, rect.page, rect.bounds)
    }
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
        Key.Zero, Key.NumPad0 -> state.fit(layout)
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
 * The score's accessibility nodes (see [ScoreNodes]): the symbols within [Reach] of the view, the input [cursor], and
 * a selected range, in a view over the whole score.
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
    // Changes only when the view has moved by half a screen or so, not as it scrolls.
    val reach by remember(layout) { derivedStateOf { Reach.of(layout, state) } }
    val minTargetPx = minTouchTargetPx()
    var view by remember { mutableStateOf<ScoreNodesView?>(null) }
    AndroidView(
        factory = { context -> ScoreNodesView(context).also { view = it } },
        modifier = Modifier.fillMaxSize(),
        update = { it.nodes.content = NodeContent(layout, state, selection, text, onTap, cursor, reach, minTargetPx) },
    )
    // As the score scrolls or zooms, the focused node's outline follows it, told at most every 100ms.
    LaunchedEffect(view) {
        val nodes = view?.nodes ?: return@LaunchedEffect
        snapshotFlow { state.offset to state.scale }.drop(1).collect {
            nodes.moved()
            delay(MOVED_INTERVAL_MS)
        }
    }
}

private const val MOVED_INTERVAL_MS = 100L

/** What a symbol's accessibility node says ([describe]) and offers ([actions]), by its reference. */
internal class SymbolText(
    val describe: (ElementRef) -> String,
    val actions: (ElementRef) -> List<ScoreAction>,
    val menu: (ScoreTap) -> Unit,
)

private val Rect.centerX: Float get() = (left + right) / 2
private val Rect.centerY: Float get() = (top + bottom) / 2
