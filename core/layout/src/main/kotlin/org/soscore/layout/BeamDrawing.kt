package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.model.BeamType
import org.soscore.model.ElementId

/** Shapes of beams, in staff spaces. */
private object BeamMetrics {
    val thickness: Float = Bravura.engravingDefaults.beamThickness

    /** Distance from one beam to the next, edge to edge plus the gap. */
    val step: Float = thickness + Bravura.engravingDefaults.beamSpacing

    /** Shortest stem from its outermost note to the beam furthest from the notes. */
    const val MIN_STEM = 3.25f

    /** A beam rises or falls by half the distance between its end notes, but by no more than this. */
    const val MAX_RISE = 1f

    /** Length of a hook: a beam a note shares with neither neighbour. */
    val hook: Float = Engraving.headWidth
}

/** The x of the stem of [plan] drawn with its main notehead column at [x]. */
internal fun stemX(plan: NoteEventPlan, x: Float): Float {
    val head = Bravura.metrics(NotationRules.noteheadGlyph(plan.event.duration.value))
    val t = Bravura.engravingDefaults.stemThickness
    return if (plan.stemUp) x + head.anchor("stemUpSE").x - t / 2 else x + head.anchor("stemDownNW").x + t / 2
}

/**
 * Draws the beams of [group], whose notes are at [xs], and returns where each note's stem ends (at the main
 * beam), for the notes to be drawn with.
 *
 * The beam slopes with the notes, by half the rise between the first and last (at most [BeamMetrics.MAX_RISE]),
 * and lies flat when a middle note is further from the beam side than both ends. It sits far enough from the
 * notes that every stem is at least [BeamMetrics.MIN_STEM] long, plus room for the extra beams, and reaches the
 * middle line.
 */
internal fun StaffDrawer.beams(group: BeamGroupPlan, xs: List<Float>): Map<ElementId, Float> {
    val up = group.stemUp
    val stems = group.events.mapIndexed { i, plan -> stemX(plan, xs[i]) }
    // For each note, its note furthest toward the beam: the highest for stems up, the lowest for stems down.
    val tips = group.events.map { plan ->
        y(if (up) plan.notes.maxOf { it.staffStep } else plan.notes.minOf { it.staffStep })
    }
    val span = (stems.last() - stems.first()).coerceAtLeast(Float.MIN_VALUE)
    val inward = (1 until tips.lastIndex).any { i ->
        if (up) tips[i] < minOf(tips.first(), tips.last()) else tips[i] > maxOf(tips.first(), tips.last())
    }
    val rise = if (inward) {
        0f
    } else {
        ((tips.last() - tips.first()) / 2).coerceIn(
            -BeamMetrics.MAX_RISE,
            BeamMetrics.MAX_RISE,
        )
    }
    val slope = rise / span
    val levels = group.beams.maxOf { it.size }
    val reach = BeamMetrics.MIN_STEM + (levels - 1) * BeamMetrics.step
    val middle = y(Staff.MIDDLE_LINE)
    // Where the main beam's outer edge crosses the first stem: as close to the notes as every stem allows.
    val start = stems.indices.map { i ->
        val needed = if (up) minOf(tips[i] - reach, middle) else maxOf(tips[i] + reach, middle)
        needed - slope * (stems[i] - stems.first())
    }.let { if (up) it.min() else it.max() }
    fun beamY(x: Float) = start + slope * (x - stems.first())

    drawBeamLevels(group, stems, ::beamY)
    return group.events.indices.associate { i -> group.events[i].event.id to beamY(stems[i]) }
}

/** Each level of beam, from the main beam inward toward the notes: full beams between stems, hooks on their own. */
private fun StaffDrawer.drawBeamLevels(group: BeamGroupPlan, stems: List<Float>, beamY: (Float) -> Float) {
    val toward = if (group.stemUp) 1f else -1f
    val t = Bravura.engravingDefaults.stemThickness / 2
    for (level in 0 until group.beams.maxOf { it.size }) {
        // The middle of this beam, measured from the main beam's outer edge.
        val offset = toward * (level * BeamMetrics.step + BeamMetrics.thickness / 2)
        fun beam(x1: Float, x2: Float) = line(x1, beamY(x1) + offset, x2, beamY(x2) + offset, BeamMetrics.thickness)
        var start: Int? = null
        group.beams.forEachIndexed { i, beams ->
            when (beams.getOrNull(level)) {
                BeamType.BEGIN -> start = i
                BeamType.END -> start?.let { beam(stems[it] - t, stems[i] + t) }.also { start = null }
                BeamType.FORWARD_HOOK -> beam(stems[i] - t, stems[i] + BeamMetrics.hook)
                BeamType.BACKWARD_HOOK -> beam(stems[i] - BeamMetrics.hook, stems[i] + t)
                BeamType.CONTINUE, null -> Unit
            }
        }
    }
}
