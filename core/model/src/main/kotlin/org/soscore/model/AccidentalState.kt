package org.soscore.model

/**
 * Tracks which accidentals are in force within one measure, to decide which notes
 * need a written accidental. An accidental applies to the same staff position
 * until the end of the measure.
 *
 * The layout uses it to draw accidentals, and the MusicXML writer to write `<accidental>`, so both agree.
 */
class AccidentalState(private val key: KeySignature) {
    private val inForce = HashMap<Int, Int>()

    /** The accidental to write for [pitch], or null if none is needed. Updates the state. */
    fun accidentalFor(pitch: Pitch): Int? {
        val current = inForce[pitch.diatonicIndex] ?: key.alterFor(pitch.step)
        if (current == pitch.alter) return null
        inForce[pitch.diatonicIndex] = pitch.alter
        return pitch.alter
    }
}
