package org.soscore.render

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import kotlin.math.abs
import org.soscore.layout.ScoreLayout
import org.soscore.model.ElementId

/**
 * A symbol about to be placed by touch or stylus, drawn as a ghost where it would go: [offset] ticks into measure
 * [measureId] (the first part's), on staff [staff] of part [part], at staff position [step]. A [rest], or a note
 * added to the chord already there ([chord]), looks different from a new note; a [sign] (a clef, dynamic, staccato and
 * the like) is a bar through the staff where it goes.
 */
class Ghost(
    val measureId: ElementId,
    val part: Int,
    val staff: Int,
    val offset: Int,
    val step: Int,
    val rest: Boolean = false,
    val chord: Boolean = false,
    val sign: Boolean = false,
)

/**
 * Placing symbols by touch and stylus, in Add mode: [snap] gives the ghost for a point on page `page`, in staff spaces
 * from its corner, or null if nothing would go there; [place] places a symbol there.
 */
class Placing(val snap: (page: Int, x: Float, y: Float) -> Ghost?, val place: (page: Int, x: Float, y: Float) -> Unit)

/**
 * Moving symbols by dragging them, in Edit mode: [start] says whether a drag starting at a tap on a symbol moves it;
 * [preview] gives the ghost of where it would go with the finger at a point on page `page`, in staff spaces; [finish]
 * moves it there.
 */
class SymbolDragging(
    val start: (ScoreTap) -> Boolean,
    val preview: (page: Int, x: Float, y: Float) -> Ghost?,
    val finish: (page: Int, x: Float, y: Float) -> Unit,
)

/** Whether a symbol drag has this gesture, so one finger doesn't scroll meanwhile. */
internal class DragOwner {
    var owned = false
}

/**
 * Dragging scrolls and pinching zooms. While [placing] is true, or [drag] owns the gesture, one finger places or
 * moves symbols instead, so scrolling takes two. Nothing moves until the fingers have moved past the touch slop, so
 * a tap stays a tap.
 */
internal fun Modifier.panAndZoom(state: ScoreViewState, drag: DragOwner, placing: () -> Boolean): Modifier =
    pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var moving = false
            var travel = Offset.Zero
            var scaled = 1f
            do {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                val oneFingerScrolls = !placing() && !drag.owned
                if (state.scale != 0f && (oneFingerScrolls || fingers >= 2)) {
                    val pan = event.calculatePan()
                    val zoom = event.calculateZoom()
                    if (!moving) {
                        travel += pan
                        scaled *= zoom
                        moving = travel.getDistance() > viewConfiguration.touchSlop || abs(1f - scaled) > ZOOM_SLOP
                    }
                    if (moving) {
                        if (pan != Offset.Zero || zoom != 1f) state.handMoves++
                        state.offset += pan
                        if (zoom != 1f) state.zoomBy(zoom, event.calculateCentroid())
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                }
            } while (event.changes.any { it.pressed })
        }
    }

/**
 * Taps report what they hit, double taps fit the score to the view, and long presses ask for the menu of what they
 * hit; not while [placing], when a tap places a symbol. Accessibility clicks don't come this way, so a screen
 * reader's double tap still reaches each symbol's node.
 */
internal fun Modifier.taps(
    state: ScoreViewState,
    layout: () -> ScoreLayout,
    minTargetPx: () -> Float,
    onTap: (ScoreTap) -> Unit,
    onMenu: (ScoreTap) -> Unit,
    placing: () -> Boolean,
): Modifier = pointerInput(state) {
    detectTapGestures(
        onDoubleTap = {
            if (!placing()) {
                state.handMoves++
                state.fit(layout())
            }
        },
        onLongPress = { pos -> if (!placing()) hitTest(layout(), state, pos, minTargetPx())?.let(onMenu) },
        onTap = { pos -> if (!placing()) hitTest(layout(), state, pos, minTargetPx())?.let(onTap) },
    )
}

/**
 * Dragging a symbol, if [dragging] takes it: after the touch slop, the ghost shows where it would go, and lifting
 * moves it there; a second finger cancels it, for scrolling. While it has the gesture, [owner] keeps one finger from
 * scrolling.
 */
internal fun Modifier.symbolDrags(
    state: ScoreViewState,
    layout: () -> ScoreLayout,
    minTargetPx: () -> Float,
    owner: DragOwner,
    dragging: () -> SymbolDragging?,
    show: (Ghost?) -> Unit,
): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val drag = claim(dragging(), hitTest(layout(), state, down.position, minTargetPx())) ?: return@awaitEachGesture
        owner.owned = true
        var moving = false
        var last = down.position
        var cancelled = false
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) cancelled = true
            val change = event.changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }
            if (change != null && !cancelled) {
                last = change.position
                moving = moving || (last - down.position).getDistance() > viewConfiguration.touchSlop
                if (moving) {
                    change.consume()
                    show(state.toPage(layout(), last)?.let { (p, x, y) -> drag.preview(p, x, y) })
                }
            }
            if (cancelled) show(null)
        } while (change != null)
        show(null)
        owner.owned = false
        if (moving && !cancelled) state.toPage(layout(), last)?.let { (p, x, y) -> drag.finish(p, x, y) }
    }
}

/**
 * In Add mode ([placing] not null), a finger or pen on the page shows a [Ghost] where a symbol would go, through
 * [show], and lifting it places the symbol there. A second finger turns it into scrolling instead. A pen hovering
 * over the page shows the ghost too, on pens that report hovering. Palm rejection: while a pen is in use, a touch
 * that isn't the pen places nothing.
 */
internal fun Modifier.placing(
    state: ScoreViewState,
    layout: () -> ScoreLayout,
    placing: () -> Placing?,
    show: (Ghost?) -> Unit,
): Modifier {
    val pen = PenWatch()
    val snap = Snapper(state, layout, placing)
    return presses(state, placing, pen, snap, show).penHover(state, pen, snap, show)
}

/** A finger or pen pressed on the page shows the ghost, and lifting it places; a second finger cancels it. */
private fun Modifier.presses(
    state: ScoreViewState,
    placing: () -> Placing?,
    pen: PenWatch,
    snap: Snapper,
    show: (Ghost?) -> Unit,
): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (placing() == null || (down.type == PointerType.Touch && pen.inUse())) return@awaitEachGesture
        var last = snap(down.position)
        show(last?.ghost)
        var cancelled = false
        do {
            val event = awaitPointerEvent()
            // A second finger: scrolling or zooming, not placing.
            if (event.changes.count { it.pressed } >= 2) cancelled = true
            val change = event.changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }
            if (change != null && !cancelled) last = snap(change.position)
            show(last?.ghost?.takeUnless { cancelled })
        } while (change != null)
        show(null)
        if (!cancelled) last?.let { placing()?.place(it.page, it.x, it.y) }
    }
}

/** A pen hovering, or touching, over the page: the ghost follows it, and touches don't place meanwhile. */
private fun Modifier.penHover(state: ScoreViewState, pen: PenWatch, snap: Snapper, show: (Ghost?) -> Unit): Modifier =
    pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val stylus =
                    event.changes.firstOrNull { it.type == PointerType.Stylus || it.type == PointerType.Eraser }
                        ?: continue
                pen.seen()
                if (event.type == PointerEventType.Exit) show(null)
                if (!stylus.pressed && event.type == PointerEventType.Move) show(snap(stylus.position)?.ghost)
            }
        }
    }

/** When a pen was last over the page, for palm rejection. */
private class PenWatch {
    private var last = 0L

    fun seen() {
        last = SystemClock.uptimeMillis()
    }

    fun inUse(): Boolean = SystemClock.uptimeMillis() - last < PEN_RECENT_MS
}

/** A point on a page, in staff spaces from its corner, and the ghost of what would be placed there. */
private class Snap(val page: Int, val x: Float, val y: Float, val ghost: Ghost)

/** Snaps screen points to what [placing] would place there, on the page under them. */
private class Snapper(
    private val state: ScoreViewState,
    private val layout: () -> ScoreLayout,
    private val placing: () -> Placing?,
) {
    operator fun invoke(pos: Offset): Snap? {
        val p = placing() ?: return null
        val (page, x, y) = state.toPage(layout(), pos) ?: return null
        return p.snap(page, x, y)?.let { Snap(page, x, y, it) }
    }
}

/** [drag], if it takes a drag starting at [tap]: one on a symbol it can move. */
private fun claim(drag: SymbolDragging?, tap: ScoreTap?): SymbolDragging? =
    drag?.takeIf { tap?.hit != null && it.start(tap) }

/** How long after a pen was last over the page touches still don't place anything, in milliseconds. */
private const val PEN_RECENT_MS = 1500L

/** How far a pinch must zoom before it counts as zooming rather than a tap. */
private const val ZOOM_SLOP = 0.02f

/**
 * Selecting a range of measures by dragging across the page, in Edit mode: [select] is given the points on the page
 * where the drag started and where it is now, as (page, x, y) in staff spaces, as it moves; [finish] when it ends.
 */
class RangeDragging(
    val select: (from: Triple<Int, Float, Float>, to: Triple<Int, Float, Float>) -> Unit,
    val finish: () -> Unit,
)

/**
 * Dragging across the paper, away from any symbol, selects a range, if [ranging] takes it. A finger holds still for
 * a long press first, so that a plain drag still scrolls; a mouse drags at once. While it has the gesture, [owner]
 * keeps one finger from scrolling.
 */
internal fun Modifier.rangeDrags(
    state: ScoreViewState,
    layout: () -> ScoreLayout,
    minTargetPx: () -> Float,
    owner: DragOwner,
    ranging: () -> RangeDragging?,
): Modifier = pointerInput(state) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val range = ranging() ?: return@awaitEachGesture
        if (hitTest(layout(), state, down.position, minTargetPx())?.hit != null) return@awaitEachGesture
        val mouse = down.type == PointerType.Mouse
        if (!mouse && !heldForLongPress(down)) return@awaitEachGesture
        val from = state.toPage(layout(), down.position) ?: return@awaitEachGesture
        owner.owned = true
        var selected = !mouse
        if (selected) range.select(from, from)
        do {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id }?.takeIf { it.pressed }
            if (change != null &&
                (selected || (change.position - down.position).getDistance() > viewConfiguration.touchSlop)
            ) {
                change.consume()
                selected = true
                state.toPage(layout(), change.position)?.let { range.select(from, it) }
            }
        } while (change != null)
        owner.owned = false
        if (selected) range.finish()
    }
}

/** Whether the finger that went [down] held still for a long press, rather than lifting or moving first. */
private suspend fun AwaitPointerEventScope.heldForLongPress(down: PointerInputChange): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitLiftOrMove(down) } == null

/** Waits until the finger that went [down] lifts, moves past the touch slop, or another finger comes down. */
private suspend fun AwaitPointerEventScope.awaitLiftOrMove(down: PointerInputChange) {
    while (true) {
        val event = awaitPointerEvent()
        val change = event.changes.firstOrNull { it.id == down.id }
        val away = change == null || !change.pressed ||
            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
        if (away || event.changes.count { it.pressed } > 1) return
    }
}
