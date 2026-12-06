package org.soscore.model

/**
 * Where the measures of a score are in time, as written (repeats not taken), in ticks from its start: what a hairpin's
 * length is counted in. Every part's measure starts together, as they're drawn and played.
 */
object MeasureTimes {
    /**
     * Each measure's length, by index: its time signature's, or more if a staff of any part holds more; a pickup, what
     * it holds.
     */
    fun lengths(score: Score): List<Int> {
        val count = score.parts.maxOfOrNull { it.measures.size } ?: 0
        var time = TimeSignature.FOUR_FOUR
        return (0 until count).map { i ->
            score.parts.firstOrNull()?.measures?.getOrNull(i)?.time?.let { time = it }
            val held = score.parts.maxOf { part ->
                part.measures.getOrNull(i)?.staves?.maxOf { staff ->
                    staff.events.sumOf { if (it is RestEvent && it.fullMeasure) 0 else it.duration.ticks }
                } ?: 0
            }
            val pickup = score.parts.firstOrNull()?.measures?.getOrNull(i)?.pickup == true
            if (pickup && held > 0) held else maxOf(time.measureTicks, held)
        }
    }

    /** Where each measure starts, by index, and last, where the score ends: one more than there are measures. */
    fun starts(score: Score): List<Int> = lengths(score).runningFold(0) { at, length -> at + length }

    /**
     * Where [tick] is, given [starts]: the measure it's in and how far into it. A moment where a measure starts is the
     * end of the one before if [asEnd] (so a hairpin to a barline ends there, not at the next line's start); a moment
     * at or past the end of the score, the end of the last measure.
     */
    fun locate(starts: List<Int>, tick: Int, asEnd: Boolean = false): Moment {
        val last = starts.size - 2
        if (last < 0) return Moment(0, 0)
        val m = starts.indexOfLast { it < tick || (!asEnd && it == tick) }.coerceIn(0, last)
        return Moment(m, minOf(tick, starts[last + 1]) - starts[m])
    }
}

/** [offset] ticks into measure [measure], by index. */
data class Moment(val measure: Int, val offset: Int)
