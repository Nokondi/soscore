package org.soscore.layout

import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.EngravingDefaults
import org.soscore.layout.smufl.Glyph

/**
 * Where a notehead was drawn: its left edge, its right edge including any dots after it (where a tie starts), and
 * the y of its staff position.
 */
internal class HeadPosition(val left: Float, val right: Float, val y: Float)

/**
 * Collects the drawn items and tap targets for one staff: staff [staff] of its part (0 at the top), whose top
 * line is at [staffTop]. Also used for the lines and text that belong to a whole line of music.
 *
 * Drawing of specific symbols lives in extension functions:
 * clefs, keys and time signatures in AttributeDrawing.kt, notes and rests in EventDrawing.kt.
 */
internal class StaffDrawer(val staffTop: Float, val staff: Int = 0) {
    val items = mutableListOf<LayoutItem>()
    val hits = mutableListOf<HitTarget>()

    /** Where each note drawn so far sits, so ties can be drawn between them once the line is done. */
    val heads = mutableMapOf<ElementRef.NoteRef, HeadPosition>()

    val defaults: EngravingDefaults = Bravura.engravingDefaults

    fun y(step: Int): Float = Staff.y(staffTop, step)

    fun glyph(
        glyph: Glyph,
        x: Float,
        y: Float,
        owner: ElementRef?,
        hit: Boolean = owner != null,
        scale: Float = 1f,
    ): GlyphItem {
        val item = GlyphItem(glyph, x, y, owner, scale)
        items += item
        if (hit && owner != null) hits += HitTarget(owner, item.bounds.inflate(Engraving.HIT_SLOP))
        return item
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, thickness: Float, owner: ElementRef? = null) {
        items += LineItem(x1, y1, x2, y2, thickness, owner)
    }

    fun staffLines(left: Float, right: Float) {
        for (step in Staff.BOTTOM_LINE..Staff.TOP_LINE step Staff.STEPS_PER_SPACE) {
            line(left, y(step), right, y(step), defaults.staffLineThickness)
        }
    }
}
