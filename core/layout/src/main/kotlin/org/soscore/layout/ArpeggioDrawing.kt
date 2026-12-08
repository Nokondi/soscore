package org.soscore.layout

import org.soscore.model.Arpeggio

/**
 * Draws [plan]'s arpeggio, if it has one, for a chord whose notes start at [x]: a wavy line in the room the planner
 * left of the chord, its accidentals and any notehead set to the left, reaching half a space past its lowest and
 * highest notes, with an arrowhead at the end it's rolled towards (Gould).
 */
internal fun StaffDrawer.arpeggio(plan: NoteEventPlan, x: Float) {
    val arpeggio = plan.event.arpeggio ?: return
    val owner = ElementRef.EventRef(plan.event.id)
    val steps = plan.notes.map { it.staffStep }
    val top = y(steps.max()) - OVERHANG
    val bottom = y(steps.min()) + OVERHANG
    // Right of its grace notes, if it has any.
    val centre = x - plan.leftWidth + plan.graceWidth + Engraving.ARPEGGIO_AMPLITUDE
    items += LayoutItem.WavyLineItem(
        centre,
        bottom,
        centre,
        top,
        Engraving.ARPEGGIO_AMPLITUDE,
        Engraving.ARPEGGIO_WAVELENGTH,
        Engraving.ARPEGGIO_THICKNESS,
        owner,
    )
    when (arpeggio) {
        Arpeggio.PLAIN -> Unit
        Arpeggio.UP -> arrowhead(centre, top - ARROW_REACH, 1f, owner)
        Arpeggio.DOWN -> arrowhead(centre, bottom + ARROW_REACH, -1f, owner)
    }
}

/** An open arrowhead whose tip is at ([x], [tipY]), pointing up if [direction] is 1, or down if it's -1. */
private fun StaffDrawer.arrowhead(x: Float, tipY: Float, direction: Float, owner: ElementRef) {
    val backY = tipY + direction * ARROW_LENGTH
    line(x, tipY, x - ARROW_HALF_WIDTH, backY, Engraving.ARPEGGIO_THICKNESS, owner)
    line(x, tipY, x + ARROW_HALF_WIDTH, backY, Engraving.ARPEGGIO_THICKNESS, owner)
}

/** How far an arpeggio reaches past its outermost notes, from their centres. */
private const val OVERHANG = 0.75f

/** An arrowhead: how far its tip is past the wavy line's end, how far back its sides reach, and how wide it is. */
private const val ARROW_REACH = 0.25f
private const val ARROW_LENGTH = 0.55f
private const val ARROW_HALF_WIDTH = 0.3f
