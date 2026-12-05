package org.soscore.layout

import org.soscore.model.ElementId
import org.soscore.model.NoteEvent
import org.soscore.model.Slur
import org.soscore.model.Slurs

/**
 * A slur on one staff, as the layout needs it: the measures it starts and ends in, the events strictly between its
 * ends ([inner]), and which side it goes: [above], unless every stem under it points up, when it goes below, by the
 * noteheads.
 */
internal class SlurSpan(
    val slur: Slur,
    val fromMeasure: Int,
    val toMeasure: Int,
    val inner: Set<ElementId>,
    val above: Boolean,
) {
    /** What drawing it on a line depends on, by value, for [systemKey]. */
    val key: List<Any> get() = listOf(slur, fromMeasure, toMeasure, above, inner.size)
}

/** The slurs on staff [staff] that a line of measures [range] shows some of. */
internal fun LayoutPlan.slurs(staff: Int, range: IntRange): List<SlurSpan> =
    slurSpans[staff].filter { it.fromMeasure <= range.last && it.toMeasure >= range.first }

/** Staff [s]'s slurs in [plan], each with where it is and which side it goes. */
internal fun slurSpans(plan: LayoutPlan, s: Int): List<SlurSpan> {
    val staffInPart = plan.staves[s].staffInPart
    val measureEvents = plan.staves[s].part.measures.map { it.staves[staffInPart].events }
    if (measureEvents.none { events -> events.any { (it as? NoteEvent)?.slurTo != null } }) return emptyList()
    val events = measureEvents.flatten()
    val measureOf = measureEvents.flatMapIndexed { m, list -> List(list.size) { m } }
    val index = events.withIndex().associate { (i, e) -> e.id to i }
    val stemUp = plan.measures.flatMap { it.columns }.flatMap { it.entries }
        .filter { it.staff == s }
        .mapNotNull { entry -> (entry.plan as? NoteEventPlan)?.let { it.event.id to it.stemUp } }
        .toMap()
    return Slurs.of(events).map { slur ->
        val a = index.getValue(slur.from)
        val b = index.getValue(slur.to)
        val under = events.subList(a, b + 1).mapNotNull { stemUp[it.id] }
        SlurSpan(
            slur,
            measureOf[a],
            measureOf[b],
            events.subList(a + 1, b).map {
                it.id
            }.toSet(),
            above = !under.all { it },
        )
    }
}
