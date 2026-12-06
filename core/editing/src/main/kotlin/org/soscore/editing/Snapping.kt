package org.soscore.editing

import kotlin.math.abs
import org.soscore.layout.ScoreLayout
import org.soscore.layout.StaffSlot
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score

/** Where a touch or stylus on the page would enter music: a cursor position, and the note there, if it's on one. */
class Snapped(val cursor: InputCursor, val note: ElementId?)

/** Turning a point on the page into the position music entered there would go, as the cursor would reach it. */
object Snapping {
    /**
     * Where a note [duration] long placed at ([x], [y]) on page [page] would go, in staff spaces from the page's
     * corner: the nearest staff of the line of music there, the nearest staff position, and the nearest moment in
     * the measure the cursor can stop at (a note's start, a step of [duration] into a rest, or the end of the staff).
     * Null if the point isn't near a line of music.
     */
    fun at(score: Score, layout: ScoreLayout, page: Int, x: Float, y: Float, duration: Duration): Snapped? {
        val systems = layout.pages.getOrNull(page)?.systems ?: return null
        val system = systems.firstOrNull { y in it.top - REACH..it.bottom + REACH } ?: return null
        val staff = system.staves.minBy { abs(y - it.yOf(MIDDLE_LINE)) }
        val slot = system.measures.firstOrNull { x < it.right } ?: system.measures.lastOrNull() ?: return null
        val measure = score.parts.first().measures.indexOfFirst { it.id == slot.measureId }
        if (measure < 0 || measure > score.parts[staff.part].measures.lastIndex) return null
        val ticks = Cursors.positions(score, staff.part, staff.staff, measure, duration)
        // A tap lands on a notehead's middle, half a notehead right of where its column starts.
        val tick = ticks.minBy { abs(slot.positions.xAt(it) + HALF_NOTEHEAD - x) }
        val cursor = InputCursor(staff.part, staff.staff, measure, tick, step(staff, y))
        return Snapped(cursor, (Cursors.eventAt(score, cursor) as? NoteEvent)?.id)
    }

    private fun step(staff: StaffSlot, y: Float): Int = staff.staffStepAt(y).coerceIn(InputCursor.STEPS)

    /** How far above and below a line of music's staves a point still counts as on it, in staff spaces. */
    private const val REACH = 4f
    private const val HALF_NOTEHEAD = 0.6f
}

/** The note, chord or rest that starts where [cursor] is, if one does. */
fun Cursors.eventAt(score: Score, cursor: InputCursor): Event? =
    score.placedIn(cursor.part, cursor.staff, cursor.measure).firstOrNull { it.start == cursor.tick }?.event

/**
 * The moments in measure [measure] of staff [staff] of part [part] the cursor can stop at, as ticks into the
 * measure: each note's start, and each step of [duration] into a rest (fitted to its tuplet, in one), plus the end of
 * the staff in its last measure.
 */
fun Cursors.positions(score: Score, part: Int, staff: Int, measure: Int, duration: Duration): List<Int> {
    val placed = score.placedIn(part, staff, measure)
    val ticks = placed.flatMap { p ->
        if (p.event is RestEvent) {
            (
                p.start until p.end step stepThrough(
                    p.event,
                    duration,
                )
                ).toList()
        } else {
            listOf(p.start)
        }
    }
    val last = measure == score.parts[part].measures.lastIndex
    return if (last || ticks.isEmpty()) ticks + score.capacity(part, measure, staff) else ticks
}
