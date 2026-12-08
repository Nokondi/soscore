package org.soscore.layout

import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.MeasureTimes
import org.soscore.model.Moment

/**
 * A hairpin on one staff, as the layout needs it: its [direction], and where it [starts] and [ends] in the score's
 * time ([MeasureTimes]), as ticks and as measures. A hairpin ending where a measure starts ends at the barline before.
 */
internal class HairpinSpan(
    val direction: Direction,
    val startTick: Int,
    val endTick: Int,
    val start: Moment,
    val end: Moment,
) {
    val hairpin: DirectionContent.Hairpin get() = direction.content as DirectionContent.Hairpin

    /** What drawing it on a line depends on, by value, for [systemKey]. */
    val key: List<Any> get() = listOf(direction, start, end)
}

/** The hairpins on staff [staff] that a line of measures [range] shows some of. */
internal fun LayoutPlan.hairpins(staff: Int, range: IntRange): List<HairpinSpan> =
    hairpinSpans[staff].filter { it.start.measure <= range.last && it.end.measure >= range.first }

/** The pedals on staff [staff] that a line of measures [range] shows some of. */
internal fun LayoutPlan.pedals(staff: Int, range: IntRange): List<HairpinSpan> =
    pedalSpans[staff].filter { it.start.measure <= range.last && it.end.measure >= range.first }

/** Staff [s]'s hairpins in [plan], or its pedals if [pedals], each with where it starts and ends. */
internal fun hairpinSpans(plan: LayoutPlan, s: Int, pedals: Boolean = false): List<HairpinSpan> {
    val staffInPart = plan.staves[s].staffInPart
    return plan.staves[s].part.measures.flatMapIndexed { m, measure ->
        measure.directions.filter {
            it.staff == staffInPart && it.content is DirectionContent.Lasting &&
                (it.content is DirectionContent.Pedal) == pedals
        }.map { d ->
            val from = plan.starts[m] + d.offset
            val to = from + (d.content as DirectionContent.Lasting).length
            HairpinSpan(d, from, to, Moment(m, d.offset), MeasureTimes.locate(plan.starts, to, asEnd = true))
        }
    }
}
