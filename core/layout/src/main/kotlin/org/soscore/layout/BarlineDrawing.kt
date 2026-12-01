package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Barline

/** Staff positions of repeat dots: the second and third spaces. */
private const val REPEAT_DOT_LOW_STEP = 3
private const val REPEAT_DOT_HIGH_STEP = 5

/** Widths of barlines and repeat signs, from Bravura's engraving defaults, in staff spaces. */
internal object Barlines {
    private val defaults = Bravura.engravingDefaults
    val thin: Float = defaults.thinBarlineThickness
    val thick: Float = defaults.thickBarlineThickness
    private val dotWidth: Float = Bravura.metrics(Glyph.RepeatDot).width

    /** Gap between a repeat sign's dots and its thin line. */
    val dotGap: Float = defaults.repeatBarlineDotSeparation

    /** How far an end barline of [type] reaches left of the measure's right edge. */
    fun endWidth(type: Barline): Float = when (type) {
        Barline.REGULAR -> thin
        Barline.DOUBLE -> 2 * thin + defaults.barlineSeparation
        Barline.FINAL -> thick + defaults.thinThickBarlineSeparation + thin
        Barline.REPEAT_END -> thick + defaults.thinThickBarlineSeparation + thin + dotGap + dotWidth
    }

    /** Width of a start-repeat sign: thick line, thin line, dots. */
    val startRepeatWidth: Float = thick + defaults.thinThickBarlineSeparation + thin + dotGap + dotWidth

    /** Space a start-repeat sign takes in a measure, beyond the usual space after a barline. */
    val startRepeatRoom: Float = startRepeatWidth + Engraving.MEASURE_PAD_LEFT

    /** Space an end barline takes in a measure, beyond the usual space before a barline. */
    fun endRoom(type: Barline): Float = endWidth(type) - thin

    val thinThickGap: Float = defaults.thinThickBarlineSeparation
    val thinThinGap: Float = defaults.barlineSeparation
}

/**
 * Draws an end barline of [type] whose right edge is at [x], from the top line of the staff at [topStaff] to the
 * bottom line of the one at [bottomStaff]: the staves of one part. Repeat dots go on every staff in [staffTops].
 */
internal fun StaffDrawer.endBarline(
    x: Float,
    type: Barline,
    topStaff: Float,
    bottomStaff: Float,
    staffTops: List<Float>,
) {
    val top = Staff.y(topStaff, Staff.TOP_LINE) - defaults.staffLineThickness / 2
    val bottom = Staff.y(bottomStaff, Staff.BOTTOM_LINE) + defaults.staffLineThickness / 2
    val thin = Barlines.thin
    val thick = Barlines.thick
    fun vertical(at: Float, width: Float) = line(at + width / 2, top, at + width / 2, bottom, width)
    when (type) {
        Barline.REGULAR -> vertical(x - thin, thin)

        Barline.DOUBLE -> {
            vertical(x - thin, thin)
            vertical(x - 2 * thin - Barlines.thinThinGap, thin)
        }

        Barline.FINAL, Barline.REPEAT_END -> {
            vertical(x - thick, thick)
            val thinLeft = x - thick - Barlines.thinThickGap - thin
            vertical(thinLeft, thin)
            if (type == Barline.REPEAT_END) {
                val dotRight = thinLeft - Barlines.dotGap
                repeatDots(dotRight - Bravura.metrics(Glyph.RepeatDot).width, staffTops)
            }
        }
    }
}

/** Draws a start-repeat sign from [x]: thick line, thin line and dots, through the staves of one part. */
internal fun StaffDrawer.startRepeat(x: Float, topStaff: Float, bottomStaff: Float, staffTops: List<Float>) {
    val top = Staff.y(topStaff, Staff.TOP_LINE) - defaults.staffLineThickness / 2
    val bottom = Staff.y(bottomStaff, Staff.BOTTOM_LINE) + defaults.staffLineThickness / 2
    val thick = Barlines.thick
    val thin = Barlines.thin
    line(x + thick / 2, top, x + thick / 2, bottom, thick)
    val thinLeft = x + thick + Barlines.thinThickGap
    line(thinLeft + thin / 2, top, thinLeft + thin / 2, bottom, thin)
    repeatDots(thinLeft + thin + Barlines.dotGap, staffTops)
}

private fun StaffDrawer.repeatDots(x: Float, staffTops: List<Float>) {
    for (staffTop in staffTops) {
        for (step in listOf(REPEAT_DOT_LOW_STEP, REPEAT_DOT_HIGH_STEP)) {
            glyph(Glyph.RepeatDot, x, Staff.y(staffTop, step), owner = null)
        }
    }
}
