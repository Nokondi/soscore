package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Articulation
import org.soscore.model.Event

/**
 * Draws [plan]'s articulations on the notehead side, away from the stem: staccato and tenuto nearest the notes, in
 * the space beside them within the staff; staccatissimo, accent and marcato further out, and outside the staff, as
 * they're too big for a space; and its fermata above the staff, clear of everything of the note drawn from
 * [drawnFrom] in [StaffDrawer.items]. The notes start at [x].
 */
internal fun StaffDrawer.articulations(plan: NoteEventPlan, x: Float, drawnFrom: Int) {
    val marks = plan.event.articulations
    if (marks.isEmpty()) return
    val owner = ElementRef.EventRef(plan.event.id)
    val centre = x + Bravura.metrics(NotationRules.noteheadGlyph(plan.event.duration.value)).width / 2
    val above = !plan.stemUp
    val steps = plan.notes.map { it.staffStep }
    val outer = if (above) steps.max() else steps.min()
    val sign = if (above) 1 else -1
    // How far out the marks reach so far: the edge of the outermost notehead, to begin with; and the staff position
    // of the last dot or line.
    var edge = y(outer) - sign * HALF_SPACE
    var step = outer
    for (mark in ORDER.filter { it in marks }) {
        val glyph = glyphFor(mark, above)
        val m = Bravura.metrics(glyph)
        val y = if (mark in NEAR) {
            // A dot or line is centred a space further out, in a space within the staff, never on a line.
            step += sign * Staff.STEPS_PER_SPACE
            if (step in Staff.BOTTOM_LINE..Staff.TOP_LINE && Staff.isLine(step)) step += sign
            y(step) + (m.bBoxNE.y + m.bBoxSW.y) / 2
        } else {
            // Too big for a space, it goes outside the staff.
            edge = if (above) minOf(edge, y(Staff.TOP_LINE)) else maxOf(edge, y(Staff.BOTTOM_LINE))
            if (above) edge - MARK_GAP + m.bBoxSW.y else edge + MARK_GAP + m.bBoxNE.y
        }
        val item = glyph(glyph, centre - m.width / 2 - m.bBoxSW.x, y, owner, hit = false)
        edge = if (above) item.bounds.top else item.bounds.bottom
    }
    if (Articulation.FERMATA in marks) fermata(centre, drawnFrom, owner)
}

/** Draws [event]'s fermata, if it has one, over a rest whose glyph [restGlyph] starts at [x]. */
internal fun StaffDrawer.restFermata(event: Event, restGlyph: Glyph, x: Float, drawnFrom: Int) {
    if (Articulation.FERMATA !in event.articulations) return
    fermata(x + Bravura.metrics(restGlyph).width / 2, drawnFrom, ElementRef.EventRef(event.id))
}

/** A fermata centred on [centre], above the staff and the items drawn from [drawnFrom]. */
private fun StaffDrawer.fermata(centre: Float, drawnFrom: Int, owner: ElementRef) {
    val m = Bravura.metrics(Glyph.FermataAbove)
    val highest = items.subList(drawnFrom, items.size).minOfOrNull { it.top() } ?: y(Staff.TOP_LINE)
    val bottom = minOf(y(Staff.TOP_LINE), highest) - FERMATA_GAP
    glyph(Glyph.FermataAbove, centre - m.width / 2 - m.bBoxSW.x, bottom + m.bBoxSW.y, owner, hit = false)
}

/** The top of a drawn item. */
private fun LayoutItem.top(): Float = when (this) {
    is LayoutItem.GlyphItem -> bounds.top
    is LayoutItem.LineItem -> minOf(y1, y2) - thickness / 2
    else -> Float.MAX_VALUE
}

private fun glyphFor(mark: Articulation, above: Boolean): Glyph = when (mark) {
    Articulation.STACCATO -> if (above) Glyph.ArticStaccatoAbove else Glyph.ArticStaccatoBelow
    Articulation.STACCATISSIMO -> if (above) Glyph.ArticStaccatissimoAbove else Glyph.ArticStaccatissimoBelow
    Articulation.TENUTO -> if (above) Glyph.ArticTenutoAbove else Glyph.ArticTenutoBelow
    Articulation.ACCENT -> if (above) Glyph.ArticAccentAbove else Glyph.ArticAccentBelow
    Articulation.MARCATO -> if (above) Glyph.ArticMarcatoAbove else Glyph.ArticMarcatoBelow
    Articulation.FERMATA -> if (above) Glyph.FermataAbove else Glyph.FermataBelow
}

/** The marks beside the notes, nearest first; a fermata goes above the staff. */
private val ORDER = listOf(
    Articulation.STACCATO,
    Articulation.TENUTO,
    Articulation.STACCATISSIMO,
    Articulation.ACCENT,
    Articulation.MARCATO,
)

/** Marks small enough to sit in the space by the notes. */
private val NEAR = setOf(Articulation.STACCATO, Articulation.TENUTO)

private const val HALF_SPACE = 0.5f

/** Between a notehead and the mark beside it, or between two marks, in staff spaces. */
private const val MARK_GAP = 0.3f

/** Between a fermata and the staff, or whatever of its note is highest. */
private const val FERMATA_GAP = 0.6f
