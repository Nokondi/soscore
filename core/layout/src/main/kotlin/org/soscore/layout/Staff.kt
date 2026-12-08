package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph

/**
 * Geometry of a five-line staff.
 *
 * Vertical positions are counted in staff steps (lines and spaces) from the bottom line:
 * 0 is the bottom line, 1 the first space, and 8 the top line. Negative steps are below the staff.
 */
internal object Staff {
    const val BOTTOM_LINE = 0
    const val MIDDLE_LINE = 4
    const val TOP_LINE = 8

    /** The fourth line from the bottom, which a whole rest hangs from. */
    const val FOURTH_LINE = 6

    /** The space above the middle line, where dots on rests go. */
    const val THIRD_SPACE = 5

    /** Nearest ledger-line positions outside the staff. */
    const val FIRST_LEDGER_BELOW = -2
    const val FIRST_LEDGER_ABOVE = 10

    /** A line and a space make one staff space. */
    const val STEPS_PER_SPACE = 2

    /** Distance from the bottom line to the top line, in staff spaces. */
    const val HEIGHT = 4f

    fun y(staffTop: Float, step: Int): Float = staffTop + (TOP_LINE - step).toFloat() / STEPS_PER_SPACE

    fun stepAt(staffTop: Float, y: Float): Int = Math.round((staffTop + HEIGHT - y) * STEPS_PER_SPACE)

    fun isLine(step: Int): Boolean = Math.floorMod(step, STEPS_PER_SPACE) == 0

    /** The ledger lines needed to reach [step] from the staff, if any. */
    fun ledgerLines(step: Int): List<Int> = when {
        step <= FIRST_LEDGER_BELOW -> (step..FIRST_LEDGER_BELOW).filter(::isLine)
        step >= FIRST_LEDGER_ABOVE -> (FIRST_LEDGER_ABOVE..step).filter(::isLine)
        else -> emptyList()
    }
}

/** Spacing constants shared by measure planning and drawing, in staff spaces. */
internal object Engraving {
    val headWidth: Float = Bravura.metrics(Glyph.NoteheadBlack).width

    /** Horizontal room for one column of accidentals in a chord. */
    const val ACCIDENTAL_COLUMN_WIDTH = 1.1f

    /** Gap between an accidental and its notehead. */
    const val ACCIDENTAL_GAP = 0.25f

    /** Gap between a notehead and its first dot, and between successive dots. */
    const val DOT_GAP = 0.35f
    const val DOT_SPACING = 0.5f

    /** Minimum clearance to the right of an event before the next one. */
    const val EVENT_RIGHT_CLEARANCE = 0.4f

    /** Space after a barline and before the next barline. */
    const val MEASURE_PAD_LEFT = 1.2f
    const val MEASURE_PAD_RIGHT = 0.8f

    /** Gap between a clef, key signature and time signature. */
    const val ATTRIBUTE_GAP = 0.8f

    /** Gap before a clef change at the end of a measure. */
    const val CLEF_CHANGE_GAP = 0.5f

    /** Extra gap between the accidentals of a key signature. */
    const val KEY_ACCIDENTAL_GAP = 0.15f

    /** Normal stem length, measured from the notehead centre. */
    const val STEM_LENGTH = 3.5f

    /** Accidentals closer than this many staff steps would collide and go in separate columns. */
    const val ACCIDENTAL_CLEARANCE_STEPS = 6

    /** An arpeggio's wavy line: how far it waves to each side, how long a wave is, and how thick it is. */
    const val ARPEGGIO_AMPLITUDE = 0.2f
    const val ARPEGGIO_WAVELENGTH = 0.8f
    const val ARPEGGIO_THICKNESS = 0.13f

    /** Gap between an arpeggio and the chord, its accidentals and any notehead set to its left. */
    const val ARPEGGIO_GAP = 0.3f

    /** Room an arpeggio takes left of its chord. */
    const val ARPEGGIO_WIDTH = 2 * ARPEGGIO_AMPLITUDE + ARPEGGIO_GAP

    /** Room after a note that glides to the next, so its line can be seen. */
    const val GLIDE_ROOM = 1.5f

    /** Extra room around symbols for tapping. */
    const val HIT_SLOP = 0.3f
    const val NOTE_HIT_SLOP = 0.25f

    fun dotsWidth(dots: Int): Float = if (dots > 0) DOT_GAP + dots * DOT_SPACING else 0f
}
