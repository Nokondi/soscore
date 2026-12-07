package org.soscore.layout

import org.soscore.model.GlideSpan
import org.soscore.model.Glides

/** A glide on one staff, as the layout needs it: the measures it starts and ends in. */
internal class GlideLayout(val span: GlideSpan, val fromMeasure: Int, val toMeasure: Int)

/** Staff [s]'s glides in [plan], each with the measures it starts and ends in. */
internal fun glideLayouts(plan: LayoutPlan, s: Int): List<GlideLayout> {
    val staffInPart = plan.staves[s].staffInPart
    val measureEvents = plan.staves[s].part.measures.map { it.staves[staffInPart].events }
    val glides = Glides.of(measureEvents.flatten())
    if (glides.isEmpty()) return emptyList()
    val measureOf = measureEvents.withIndex().flatMap { (m, events) -> events.map { it.id to m } }.toMap()
    return glides.map { GlideLayout(it, measureOf.getValue(it.from.id), measureOf.getValue(it.to.id)) }
}

/** The glides on staff [staff] that a line of measures [range] shows some of. */
internal fun LayoutPlan.glides(staff: Int, range: IntRange): List<GlideLayout> =
    glideSpans[staff].filter { it.fromMeasure <= range.last && it.toMeasure >= range.first }
