package org.soscore.render

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import org.soscore.layout.Descriptions
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout
import org.soscore.model.ElementId

/**
 * Add mode's input cursor, as the view shows it: [offset] ticks into the measure [measureId] (the first part's
 * measure, which every part's lines up with), on staff [staff] of part [part], at staff position [step] (0 is the
 * bottom line). Assistive technology reads it as [description], offers [actions] on it, and activating it runs
 * [place], which places a note there.
 */
class ScoreCursor(
    val measureId: ElementId,
    val part: Int,
    val staff: Int,
    val offset: Int,
    val step: Int,
    val description: String,
    val actions: List<ScoreAction>,
    val place: () -> Unit,
) {
    /** What moves the cursor on the page, for scrolling it into view when it moves. */
    internal val position: List<Any> get() = listOf(measureId, part, staff, offset, step)
}

/** The page the cursor is on, and its box there, in staff spaces: a notehead's space at its position. */
internal fun ScoreCursor.bounds(layout: ScoreLayout): Pair<Int, Rect>? =
    headBounds(layout, measureId, part, staff, offset, step)

/** The page a notehead [offset] ticks into [measureId] on [staff] of [part] at [step] is on, and its box there. */
private fun headBounds(
    layout: ScoreLayout,
    measureId: ElementId,
    part: Int,
    staff: Int,
    offset: Int,
    step: Int,
): Pair<Int, Rect>? {
    val point = layout.pointAt(measureId, part, staff, offset) ?: return null
    val y = point.staff.yOf(step)
    return point.page to Rect(point.x - HEAD_MARGIN, y - HEAD_HALF_HEIGHT, point.x + HEAD_WIDTH, y + HEAD_HALF_HEIGHT)
}

/**
 * Draws [ghost]: a filled, see-through notehead where a note would go, with ledger lines off the staff, or a filled
 * block for a rest, each outlined so it stands out on the paper. Filled, it differs from the cursor's outline;
 * see-through, from the notes already there.
 */
internal fun DrawScope.drawGhost(layout: ScoreLayout, state: ScoreViewState, ghost: Ghost, colors: ScoreColors) {
    val (page, box) = headBounds(layout, ghost.measureId, ghost.part, ghost.staff, ghost.offset, ghost.step) ?: return
    val point = layout.pointAt(ghost.measureId, ghost.part, ghost.staff, ghost.offset) ?: return
    val s = state.scale
    val screen = state.toScreen(layout, page, box)
    val fill = colors.cursor.copy(alpha = GHOST_ALPHA)
    if (ghost.rest) {
        val middle = state.toScreen(layout, page, Rect(0f, point.staff.yOf(MIDDLE), 0f, 0f)).top
        val topLeft = Offset(screen.left, middle - REST_HALF * s)
        val block = Size(screen.right - screen.left, 2 * REST_HALF * s)
        drawRoundRect(fill, topLeft, block)
        // Outlined, as the see-through fill alone is too faint on white paper.
        drawRoundRect(colors.cursor, topLeft, block, style = Stroke(OUTLINE_WIDTH * s))
        return
    }
    for (ledger in point.staff.ledgerLines(ghost.step)) {
        val ly = state.toScreen(layout, page, Rect(0f, point.staff.yOf(ledger), 0f, 0f)).top
        drawLine(
            colors.cursor,
            Offset(screen.left - LEDGER_EXTRA * s, ly),
            Offset(screen.right + LEDGER_EXTRA * s, ly),
            LINE_WIDTH * s,
        )
    }
    val size = Size(screen.right - screen.left, screen.bottom - screen.top)
    drawOval(fill, Offset(screen.left, screen.top), size)
    drawOval(colors.cursor, Offset(screen.left, screen.top), size, style = Stroke(OUTLINE_WIDTH * s))
}

/**
 * Draws the cursor: an outlined notehead at its pitch, with ledger lines if it's off the staff, and a line through the
 * staff where it is. Its outline shape differs from the selection's filled box, so neither depends on color.
 */
internal fun DrawScope.drawCursor(
    layout: ScoreLayout,
    state: ScoreViewState,
    cursor: ScoreCursor,
    colors: ScoreColors,
) {
    val (page, box) = cursor.bounds(layout) ?: return
    val point = layout.pointAt(cursor.measureId, cursor.part, cursor.staff, cursor.offset) ?: return
    val s = state.scale
    val screen = state.toScreen(layout, page, box)
    val staffTop = state.toScreen(layout, page, Rect(0f, point.staff.top, 0f, 0f)).top
    val staffBottom = state.toScreen(layout, page, Rect(0f, point.staff.bottom, 0f, 0f)).top
    val x = screen.left - LINE_GAP * s
    drawLine(
        colors.cursor,
        Offset(x, minOf(staffTop, screen.top) - s),
        Offset(x, maxOf(staffBottom, screen.bottom) + s),
        strokeWidth = LINE_WIDTH * s,
        cap = StrokeCap.Round,
    )
    for (ledger in point.staff.ledgerLines(cursor.step)) {
        val ly = state.toScreen(layout, page, Rect(0f, point.staff.yOf(ledger), 0f, 0f)).top
        drawLine(
            colors.cursor,
            Offset(screen.left - LEDGER_EXTRA * s, ly),
            Offset(screen.right + LEDGER_EXTRA * s, ly),
            LINE_WIDTH * s,
        )
    }
    drawRoundRect(
        colors.cursor,
        topLeft = Offset(screen.left, screen.top),
        size = Size(screen.right - screen.left, screen.bottom - screen.top),
        cornerRadius = CornerRadius(HEAD_HALF_HEIGHT * s),
        style = Stroke(OUTLINE_WIDTH * s),
    )
}

/**
 * The cursor's accessibility node, over it on the page and first in the score's reading order, so TalkBack users find
 * it straight away: read as "Input cursor" and where it is, activated to place a note, with the cursor's actions.
 */
@Composable
internal fun CursorNode(layout: ScoreLayout, state: ScoreViewState, cursor: ScoreCursor) {
    val (page, box) = cursor.bounds(layout) ?: return
    val minPx = minTouchTargetPx()
    Box(
        Modifier
            // At least the minimum touch target each way, so it's easy to find by touch with TalkBack.
            .placeAt { state.toScreen(layout, page, box).atLeast(minPx) }
            .semantics {
                contentDescription = Descriptions.spoken("Input cursor: ${cursor.description}")
                traversalIndex = -1f
                onClick(label = "place note") {
                    cursor.place()
                    true
                }
                customActions = cursor.actions.map {
                    CustomAccessibilityAction(it.label) {
                        it.perform()
                        true
                    }
                }
            },
    )
}

/** This rectangle grown about its centre to at least [size] each way. */
private fun Rect.atLeast(size: Float): Rect {
    val cx = (left + right) / 2
    val cy = (top + bottom) / 2
    val halfW = maxOf(right - left, size) / 2
    val halfH = maxOf(bottom - top, size) / 2
    return Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
}

internal const val GHOST_ALPHA = 0.45f
private const val MIDDLE = 4
private const val REST_HALF = 1.5f

/** Notehead-sized box around the cursor's position, in staff spaces. */
private const val HEAD_WIDTH = 1.4f
private const val HEAD_MARGIN = 0.15f
private const val HEAD_HALF_HEIGHT = 0.6f

/** The line through the staff, left of the notehead box, and the outline's width, in staff spaces. */
private const val LINE_GAP = 0.35f
private const val LINE_WIDTH = 0.18f
private const val OUTLINE_WIDTH = 0.22f
private const val LEDGER_EXTRA = 0.3f
