package org.soscore.layout

import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.NoteEvent

/**
 * A tie from note [from] to the note of the same pitch in the next event on its staff ([to]), or to nothing if
 * the next event has no such note. [up] is whether it bows upward.
 */
internal class Tie(val from: ElementRef.NoteRef, val to: ElementRef.NoteRef?, val up: Boolean)

/** Shapes of ties, in staff spaces. */
private object TieMetrics {
    /** Gap between a tie's end and the notehead (or dot) it leaves or reaches. */
    const val GAP = 0.2f

    /** How far a tie's ends sit above or below the middle of the notehead. */
    const val OFFSET = 0.55f

    /** How high a tie bows, as a fraction of its length, within these limits. */
    const val BOW = 0.12f
    const val MIN_HEIGHT = 0.35f
    const val MAX_HEIGHT = 1.0f

    /** Thickness at the middle of a tie; it tapers to a point at each end. */
    const val THICKNESS = 0.22f

    /** Length of a tie with nothing to reach, and of the start of a tie continued from the line before. */
    const val STUB = 1.5f
}

/**
 * The ties on staff [s] that a line of measures [range] could draw: those of its measures and the ones either
 * side, as ties run in from the measure before and out to the one after.
 */
internal fun LayoutPlan.ties(s: Int, range: IntRange): List<Tie> {
    val around = maxOf(0, range.first - 1)..minOf(measureCount - 1, range.last + 1)
    val notePlans = around.flatMap { i -> measures[i].columns }
        .flatMap { c -> c.entries.mapNotNull { it.plan as? NoteEventPlan } }
        .associateBy { it.event.id }
    val events = around.flatMap { measure(s, it)?.staves?.getOrNull(staves[s].staffInPart)?.events.orEmpty() }
    return Ties.find(events, notePlans)
}

internal object Ties {

    /**
     * Every tie on one staff, given its [events] in order, and the plans of its notes
     * (for which way their stems point).
     */
    fun find(events: List<Event>, plans: Map<ElementId, NoteEventPlan>): List<Tie> {
        val ties = mutableListOf<Tie>()
        events.forEachIndexed { i, event ->
            if (event !is NoteEvent) return@forEachIndexed
            val plan = plans[event.id] ?: return@forEachIndexed
            val next = events.getOrNull(i + 1) as? NoteEvent
            event.notes.forEachIndexed { n, note ->
                if (!note.tiedToNext) return@forEachIndexed
                val to = next?.notes?.indexOfFirst { it.pitch == note.pitch }?.takeIf { it >= 0 }
                ties +=
                    Tie(ElementRef.NoteRef(event.id, n), to?.let { ElementRef.NoteRef(next.id, it) }, bowsUp(plan, n))
            }
        }
        return ties
    }

    /**
     * Which way the tie from note [index] of [plan] bows: away from the stem for a single note; in a chord, up
     * for the upper notes and down for the lower ones, with a middle note away from the stem.
     */
    private fun bowsUp(plan: NoteEventPlan, index: Int): Boolean {
        val ordered = plan.notes.sortedBy { it.staffStep }.map { it.index }
        val k = ordered.indexOf(index)
        val count = ordered.size
        return when {
            count > 1 && 2 * k + 1 < count -> false
            count > 1 && 2 * k + 1 > count -> true
            else -> !plan.stemUp
        }
    }
}

/**
 * Draws the ties of one staff on one line, once its notes are drawn (their positions are in [StaffDrawer.heads]).
 * A tie whose second note is on a later line runs to the end of this line, near [lineEnd]; a tie reaching a note
 * from an earlier line starts near [lineStart].
 */
internal fun StaffDrawer.ties(ties: List<Tie>, lineStart: Float, lineEnd: Float) {
    for (tie in ties) {
        val from = heads[tie.from]
        val to = tie.to?.let { heads[it] }
        when {
            // Each end at its own note's height: a clef change between them moves the pitch on the staff.
            from != null && to != null -> tie(from.right + TieMetrics.GAP, from.y, to.left - TieMetrics.GAP, to.y, tie)

            from != null -> {
                val end = if (tie.to == null) from.right + TieMetrics.STUB else lineEnd
                tie(from.right + TieMetrics.GAP, from.y, end, from.y, tie)
            }

            to != null -> tie(lineStart, to.y, to.left - TieMetrics.GAP, to.y, tie)
        }
    }
}

/** A tie from [x1] to [x2], whose ends are by noteheads centred at [y1] and [y2]. */
private fun StaffDrawer.tie(x1: Float, y1: Float, x2: Float, y2: Float, tie: Tie) {
    val length = x2 - x1
    if (length <= 0f) return
    val height = (length * TieMetrics.BOW).coerceIn(TieMetrics.MIN_HEIGHT, TieMetrics.MAX_HEIGHT)
    val offset = if (tie.up) -TieMetrics.OFFSET else TieMetrics.OFFSET
    items += LayoutItem.CurveItem(
        x1,
        y1 + offset,
        x2,
        y2 + offset,
        if (tie.up) -height else height,
        TieMetrics.THICKNESS,
        tie.from,
    )
}

/** Where a tie continued from the line before starts, before the first note it could reach. */
internal fun tieContinuationStart(contentLeft: Float): Float = contentLeft - TieMetrics.STUB
