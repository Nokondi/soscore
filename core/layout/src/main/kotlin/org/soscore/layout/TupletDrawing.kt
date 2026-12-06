package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.ElementId

/** Shapes of tuplet numbers and brackets, in staff spaces. */
private object TupletMetrics {
    /** Gap between the notes, stems or beams a tuplet spans, or the staff, and its number. */
    const val GAP = 0.5f

    /** Length of a bracket's ends, turned toward the notes. */
    const val HOOK = 0.6f

    /** Room each side of the number where the bracket breaks for it. */
    const val NUMBER_GAP = 0.3f

    val thickness: Float = Bravura.engravingDefaults.tupletBracketThickness

    /** The tuplet digits' height: they sit on their baseline and stand this high. */
    val digitHeight: Float = Bravura.metrics(Glyph.Tuplet3).bBoxNE.y
}

/**
 * Draws the number of [plan], and its bracket if it has one, on the side of the staff it goes: clear of everything
 * drawn since [from] in [items] that belongs to its notes and rests (heads, stems, flags, dots), of its beams, and of
 * the staff. [x] gives where each event's column is. The number is centred over the group, from the first event's
 * left edge to the last one's right; the bracket is left out where the number is wider than the group.
 */
internal fun StaffDrawer.tuplet(plan: TupletPlan, x: (ElementId) -> Float, from: Int) {
    val ids = plan.events.map { it.event.id }.toSet()
    val left = x(plan.events.first().event.id)
    val last = plan.events.last()
    val right = x(last.event.id) + headWidth(last)
    val boxes = items.subList(from, items.size)
        // Beams and ledger lines have no owner; those of other notes are left out by where they are.
        .filter { it.owner?.eventId() in ids || (it is LayoutItem.LineItem && it.owner == null) }
        .map { it.box() }
        .filter { it.right >= left && it.left <= right }
    // The edge the number sits against: past everything it spans, and outside the staff.
    val edge = if (plan.above) {
        minOf(boxes.minOfOrNull { it.top } ?: y(Staff.TOP_LINE), y(Staff.TOP_LINE)) - TupletMetrics.GAP
    } else {
        maxOf(boxes.maxOfOrNull { it.bottom } ?: y(Staff.BOTTOM_LINE), y(Staff.BOTTOM_LINE)) + TupletMetrics.GAP
    }
    val baseline = if (plan.above) edge else edge + TupletMetrics.digitHeight
    val digits = plan.actual.toString().map { DIGITS[it - '0'] }
    val width = digits.sumOf { Bravura.metrics(it).advance.toDouble() }.toFloat()
    var digitX = (left + right - width) / 2
    for (digit in digits) {
        glyph(digit, digitX, baseline, owner = null)
        digitX += Bravura.metrics(digit).advance
    }
    val gapLeft = (left + right - width) / 2 - TupletMetrics.NUMBER_GAP
    val gapRight = (left + right + width) / 2 + TupletMetrics.NUMBER_GAP
    // Over a single note there's no room for a bracket each side of the number: the number alone says it.
    if (plan.bracketed && gapLeft > left) {
        val middle = baseline - TupletMetrics.digitHeight / 2
        val toward = if (plan.above) TupletMetrics.HOOK else -TupletMetrics.HOOK
        val t = TupletMetrics.thickness
        line(left, middle + toward, left, middle - t / 2, t)
        line(left - t / 2, middle, gapLeft, middle, t)
        line(gapRight, middle, right + t / 2, middle, t)
        line(right, middle - t / 2, right, middle + toward, t)
    }
}

/** How wide [plan]'s notehead or rest is, from its column. */
private fun headWidth(plan: EventPlan): Float = when (plan) {
    is NoteEventPlan -> Bravura.metrics(NotationRules.noteheadGlyph(plan.event.duration.value)).width
    is RestEventPlan -> Bravura.metrics(NotationRules.restGlyph(plan.event.duration.value)).width
}

/** The event a drawn item belongs to, if it belongs to one. */
private fun ElementRef.eventId(): ElementId? = when (this) {
    is ElementRef.NoteRef -> eventId
    is ElementRef.EventRef -> eventId
    else -> null
}

private val DIGITS = listOf(
    Glyph.Tuplet0, Glyph.Tuplet1, Glyph.Tuplet2, Glyph.Tuplet3, Glyph.Tuplet4,
    Glyph.Tuplet5, Glyph.Tuplet6, Glyph.Tuplet7, Glyph.Tuplet8, Glyph.Tuplet9,
)
