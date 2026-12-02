package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Event
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/**
 * A staff of a measure whose music doesn't fill its time signature exactly: [by] ticks too long, or too short if
 * negative. Staff [staff] of part [part], measure [measure].
 */
data class MeasureProblem(val part: Int, val staff: Int, val measure: Int, val by: Int)

/**
 * Measures that are too short or too long for their time signature, as imported files can have, and edits never
 * make. A pickup is meant to be short, so it's left out.
 */
object MeasureCheck {
    fun problems(score: Score): List<MeasureProblem> = buildList {
        score.parts.forEachIndexed { p, part ->
            var time = TimeSignature.FOUR_FOUR
            part.measures.forEachIndexed { m, measure ->
                measure.time?.let { time = it }
                val full = time.measureTicks
                if (!measure.pickup) {
                    measure.staves.forEachIndexed { s, staff ->
                        val ticks = staff.events.sumOf { if (it.isMeasureRest) full else it.duration.ticks }
                        if (ticks != full) add(MeasureProblem(p, s, m, ticks - full))
                    }
                }
            }
        }
    }

    /** "Measure 3, Piano, upper staff, is too short by a quarter." */
    fun describe(score: Score, problem: MeasureProblem): String {
        val part = score.parts[problem.part]
        val number = Descriptions.measureNumber(part, problem.measure)
        val name = part.name.trim().ifEmpty { "Part ${problem.part + 1}" }
        val staff = if (part.staves > 1) "$name, ${Descriptions.staff(problem.staff, part.staves)}" else name
        val how = if (problem.by > 0) "too long" else "too short"
        return "Measure $number, $staff, is $how by ${lengthWords(kotlin.math.abs(problem.by))}."
    }

    /** The problem's measure and staff, as a range, to outline it. */
    fun ref(score: Score, problem: MeasureProblem): ElementRef.RangeRef {
        val g = score.allStaves().indexOf(problem.part to problem.staff)
        return Ranges.range(score, problem.measure, problem.measure, g, g)
    }

    /** The problem's measure and staff, selected as a range. */
    fun selection(score: Score, problem: MeasureProblem): Set<ElementRef> = Ranges.selection(score, ref(score, problem))
}

private val Event.isMeasureRest: Boolean get() = this is RestEvent && fullMeasure
