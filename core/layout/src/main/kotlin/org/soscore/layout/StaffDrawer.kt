package org.soscore.layout

import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.EngravingDefaults
import org.soscore.layout.smufl.Glyph

/**
 * Collects the drawn items and tap targets for one staff.
 *
 * Drawing of specific symbols lives in extension functions:
 * clefs, keys and time signatures in AttributeDrawing.kt, notes and rests in EventDrawing.kt.
 */
internal class StaffDrawer(val staffTop: Float) {
    val items = mutableListOf<LayoutItem>()
    val hits = mutableListOf<HitTarget>()

    val defaults: EngravingDefaults = Bravura.engravingDefaults

    fun y(step: Int): Float = Staff.y(staffTop, step)

    fun glyph(glyph: Glyph, x: Float, y: Float, owner: ElementRef?, hit: Boolean = owner != null): GlyphItem {
        val item = GlyphItem(glyph, x, y, owner)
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
        // Barline at the start of the system.
        val x = left + defaults.thinBarlineThickness / 2
        line(x, y(Staff.TOP_LINE), x, y(Staff.BOTTOM_LINE), defaults.thinBarlineThickness)
    }

    fun barline(x: Float, final: Boolean) {
        val top = y(Staff.TOP_LINE) - defaults.staffLineThickness / 2
        val bottom = y(Staff.BOTTOM_LINE) + defaults.staffLineThickness / 2
        val thin = defaults.thinBarlineThickness
        if (final) {
            val thick = defaults.thickBarlineThickness
            line(x - thick / 2, top, x - thick / 2, bottom, thick)
            val thinX = x - thick - defaults.thinThickBarlineSeparation - thin / 2
            line(thinX, top, thinX, bottom, thin)
        } else {
            line(x - thin / 2, top, x - thin / 2, bottom, thin)
        }
    }
}
