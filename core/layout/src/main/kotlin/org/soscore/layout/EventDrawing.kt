package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.NoteValue

private val DOT_WIDTH = Bravura.metrics(Glyph.AugmentationDot).width

/**
 * Draws a note or chord whose main notehead column starts at [x]. A beamed note's stem ends at [stemEnd], on its
 * beam; others get a stem of the usual length, and a flag if they need one.
 */
internal fun StaffDrawer.noteEvent(plan: NoteEventPlan, x: Float, stemEnd: Float? = null) {
    val head = NotationRules.noteheadGlyph(plan.event.duration.value)
    val from = items.size
    // Its grace notes first, as they're read before it.
    graces(plan, x - plan.leftWidth)
    // Bottom to top, which is also the order keyboard and screen-reader navigation visit them.
    for (n in plan.notes.sortedBy { it.staffStep }) note(plan, n, head, x)
    if (plan.hasStem) stemAndFlag(plan, x, head, stemEnd)
    arpeggio(plan, x)
    articulations(plan, x, from)
}

internal fun StaffDrawer.rest(plan: RestEventPlan, x: Float) {
    val value = plan.event.duration.value
    val g = NotationRules.restGlyph(value)
    val step = if (value == NoteValue.WHOLE) Staff.FOURTH_LINE else Staff.MIDDLE_LINE
    val owner = ElementRef.EventRef(plan.event.id)
    val from = items.size
    glyph(g, x, y(step), owner)
    dots(plan.event.duration.dots, x + Bravura.metrics(g).width + Engraving.DOT_GAP, Staff.THIRD_SPACE, owner)
    restFermata(plan.event, g, x, from)
}

private fun StaffDrawer.note(plan: NoteEventPlan, n: NotePlan, head: Glyph, x: Float) {
    val ref = ElementRef.NoteRef(plan.event.id, n.index)
    val headW = Bravura.metrics(head).width
    val headX = when {
        !n.displaced -> x
        plan.displacedLeft -> x - headW
        else -> x + headW
    }
    var hitBox = glyph(head, headX, y(n.staffStep), ref, hit = false).bounds

    val ext = defaults.legerLineExtension
    for (s in Staff.ledgerLines(n.staffStep)) {
        line(headX - ext, y(s), headX + headW + ext, y(s), defaults.legerLineThickness)
    }

    n.accidental?.let { alter ->
        val leftEdge = x - if (plan.displacedLeft) headW else 0f
        hitBox = hitBox.union(accidental(alter, n, leftEdge, ref))
    }

    val dotsX = x + headW * (if (plan.displacedRight) 2 else 1) + Engraving.DOT_GAP
    val dotStep = if (Staff.isLine(n.staffStep)) n.staffStep + 1 else n.staffStep
    dots(plan.event.duration.dots, dotsX, dotStep, ref)
    val dots = plan.event.duration.dots
    val right = if (dots > 0) dotsX + (dots - 1) * Engraving.DOT_SPACING + DOT_WIDTH else headX + headW
    heads[ref] = HeadPosition(headX, right, y(n.staffStep))

    hits += HitTarget(ref, hitBox.inflate(Engraving.NOTE_HIT_SLOP))
}

/** Draws an accidental in its column left of [leftEdge]. Returns its bounds. */
private fun StaffDrawer.accidental(alter: Int, n: NotePlan, leftEdge: Float, ref: ElementRef): Rect {
    val g = NotationRules.accidentalGlyph(alter)
    val m = Bravura.metrics(g)
    val x = leftEdge - Engraving.ACCIDENTAL_GAP - n.accidentalColumn * Engraving.ACCIDENTAL_COLUMN_WIDTH -
        m.width - m.bBoxSW.x
    return glyph(g, x, y(n.staffStep), ref, hit = false).bounds
}

private fun StaffDrawer.dots(count: Int, x: Float, step: Int, owner: ElementRef) {
    var dx = x
    repeat(count) {
        glyph(Glyph.AugmentationDot, dx, y(step), owner, hit = false)
        dx += Engraving.DOT_SPACING
    }
}

private fun StaffDrawer.stemAndFlag(plan: NoteEventPlan, x: Float, head: Glyph, stemEnd: Float?) {
    val owner = ElementRef.EventRef(plan.event.id)
    val m = Bravura.metrics(head)
    val t = defaults.stemThickness
    val top = y(plan.notes.maxOf { it.staffStep })
    val bottom = y(plan.notes.minOf { it.staffStep })
    val middle = y(Staff.MIDDLE_LINE)
    val flag = if (plan.beamed) null else NotationRules.flagGlyph(plan.event.duration.value, plan.stemUp)

    // Stems are normally STEM_LENGTH long, but always reach the middle line; a beamed stem reaches its beam.
    val anchor = m.anchor(if (plan.stemUp) "stemUpSE" else "stemDownNW")
    val stemX = stemX(plan, x)
    val startY = (if (plan.stemUp) bottom else top) - anchor.y
    val endY = stemEnd ?: if (plan.stemUp) {
        minOf(top - Engraving.STEM_LENGTH, middle)
    } else {
        maxOf(bottom + Engraving.STEM_LENGTH, middle)
    }
    line(stemX, startY, stemX, endY, t, owner)

    flag?.let {
        val fa = Bravura.metrics(it).anchor(if (plan.stemUp) "stemUpNW" else "stemDownSW")
        glyph(it, stemX - t / 2 - fa.x, endY + fa.y, owner, hit = false)
    }
}
