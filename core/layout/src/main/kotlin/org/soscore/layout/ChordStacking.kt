package org.soscore.layout

import kotlin.math.abs

/*
 * How a chord's notes make room for each other, for chords and grace chords alike.
 */

/**
 * Which of the notes at [steps] move to the far side of the stem: notes a second apart can't share a column, so
 * every other one moves. Works upward from the bottom note if [headsUpward] (an up-stem), else down from the top.
 */
internal fun displacedSeconds(steps: List<Int>, headsUpward: Boolean): List<Boolean> {
    val displaced = BooleanArray(steps.size)
    val ordered = steps.indices.sortedBy { if (headsUpward) steps[it] else -steps[it] }
    ordered.zipWithNext { previous, note ->
        if (!displaced[previous] && abs(steps[note] - steps[previous]) == 1) displaced[note] = true
    }
    return displaced.toList()
}

/**
 * The column each accidental goes in, counted leftward from the notes, so that ones too close vertically don't
 * collide: [steps] has each note's staff position if it shows an accidental, or null, which gets null.
 */
internal fun accidentalColumns(steps: List<Int?>): List<Int?> {
    val columns = mutableListOf<MutableList<Int>>()
    val result = MutableList<Int?>(steps.size) { null }
    for (i in steps.indices.filter { steps[it] != null }.sortedByDescending { steps[it] }) {
        val step = steps[i] ?: continue
        var col = columns.indexOfFirst { c -> c.all { abs(it - step) >= Engraving.ACCIDENTAL_CLEARANCE_STEPS } }
        if (col < 0) {
            columns += mutableListOf<Int>()
            col = columns.lastIndex
        }
        columns[col] += step
        result[i] = col
    }
    return result
}

/** How many columns [columns], from [accidentalColumns], take. */
internal fun columnCount(columns: List<Int?>): Int = (columns.filterNotNull().maxOrNull() ?: -1) + 1
