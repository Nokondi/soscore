package org.soscore.layout

import org.soscore.model.Ending
import org.soscore.model.Endings

/** Sizes of ending brackets, in staff spaces. */
private object EndingMetrics {
    /** How far its ends turn down. */
    const val HOOK = 2f

    /** Between it and the staff, or the notes and marks above the staff. */
    const val GAP = 1f

    /** How far in from the barlines it starts and ends. */
    const val INSET = 0.3f
    const val TEXT_SIZE = 1.5f
    const val TEXT_INDENT = 0.5f
    const val THICKNESS = 0.16f
}

/** An ending's numbers as printed: "1.", "1, 2.". */
fun endingLabel(ending: Ending): String = ending.numbers.joinToString(", ") + "."

/**
 * Draws the ending brackets over this line's [measures], on the line's top staff, clear of what's drawn on it so far
 * (the page [width] across). Each starts with a hook down and its numbers, and ends with a hook down where it closes
 * ([Endings.closed]); one running on from the line before, or into the next, is open at that end. Each tap target
 * already in [StaffDrawer.hits] for one that starts here is given its place.
 */
internal fun StaffDrawer.endings(plan: LayoutPlan, measures: List<MeasureGeometry>, width: Float) {
    val part = plan.parts.firstOrNull() ?: return
    val first = measures.first().index
    val last = measures.last().index
    val brackets = plan.endingBrackets.filter { it.first <= last && it.last >= first }
    if (brackets.isEmpty()) return
    val outline = Skyline(width).apply { addAll(items) }
    for (b in brackets) {
        val startsHere = b.first >= first
        val endsHere = b.last <= last
        val left = measures.first { it.index == maxOf(b.first, first) }.left + EndingMetrics.INSET
        val right = measures.first { it.index == minOf(b.last, last) }.right - EndingMetrics.INSET
        val above = minOf(outline.top(left, right) ?: y(Staff.TOP_LINE), y(Staff.TOP_LINE))
        val y = above - EndingMetrics.GAP - EndingMetrics.HOOK
        val owner = ElementRef.EndingRef(part.measures[b.first].id)
        val t = EndingMetrics.THICKNESS
        line(left, y, right, y, t, owner)
        if (startsHere) {
            line(left, y - t / 2, left, y + EndingMetrics.HOOK, t, owner)
            val baseline = y + EndingMetrics.TEXT_SIZE * TextMetrics.ASCENT + t
            items += LayoutItem.TextItem(
                endingLabel(b.ending),
                left + EndingMetrics.TEXT_INDENT,
                baseline,
                EndingMetrics.TEXT_SIZE,
                TextAlign.LEFT,
                owner,
            )
            val at = hits.indexOfFirst { it.ref == owner }
            val bounds = Rect(left, y, right, y + EndingMetrics.HOOK).inflate(Engraving.HIT_SLOP)
            if (at >= 0) hits[at] = hits[at].copy(bounds = bounds)
        }
        if (endsHere &&
            Endings.closed(part.measures, b)
        ) {
            line(right, y - t / 2, right, y + EndingMetrics.HOOK, t, owner)
        }
    }
}
