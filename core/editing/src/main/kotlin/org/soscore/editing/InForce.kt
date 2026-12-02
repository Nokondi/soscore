package org.soscore.editing

import org.soscore.model.Clef
import org.soscore.model.KeySignature
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/** The key signature in force at measure [measure] of part [part]. */
internal fun Score.keyAt(part: Int, measure: Int): KeySignature =
    parts[part].measures.take(measure + 1).lastOrNull { it.key != null }?.key ?: KeySignature.C_MAJOR

/** The time signature in force at measure [measure] of part [part]. */
internal fun Score.timeAt(part: Int, measure: Int): TimeSignature =
    parts[part].measures.take(measure + 1).lastOrNull { it.time != null }?.time ?: TimeSignature.FOUR_FOUR

/** The clef in force on staff [staff] of part [part] at measure [measure]. */
internal fun Score.clefAt(part: Int, staff: Int, measure: Int): Clef =
    parts[part].measures.take(measure + 1).lastOrNull { it.staves[staff].clef != null }?.staves?.get(staff)?.clef
        ?: Clef.TREBLE

/** How long staff [staff] of measure [measure] of part [part] is, with a measure rest lasting a full measure. */
private fun Score.staffLength(part: Int, measure: Int, staff: Int): Int {
    val full = timeAt(part, measure).measureTicks
    return parts[part].measures[measure].staves[staff].events
        .sumOf { if (it is RestEvent && it.fullMeasure) full else it.duration.ticks }
}

/**
 * How much music staff [staff] of measure [measure] of part [part] holds: a full measure of its time signature,
 * except a pickup, which holds what it has, and an imported measure that's too short or too long, which keeps its
 * length.
 */
internal fun Score.capacity(part: Int, measure: Int, staff: Int): Int {
    val m = parts[part].measures[measure]
    val full = timeAt(part, measure).measureTicks
    if (m.pickup) return m.staves.indices.maxOf { staffLength(part, measure, it) }.takeIf { it > 0 } ?: full
    return staffLength(part, measure, staff).takeIf { it > 0 } ?: full
}
