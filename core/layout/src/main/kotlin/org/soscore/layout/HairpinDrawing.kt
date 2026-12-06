package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.model.DirectionContent
import org.soscore.model.MeasureTimes
import org.soscore.model.Moment
import org.soscore.model.Placement

/** Sizes of hairpins, in staff spaces. */
private object HairpinMetrics {
    /** How wide its open end is. */
    const val OPENING = 1f

    /** Room left between it and a dynamic at either end, or the barline it runs to. */
    const val GAP = 0.4f

    /** The box it's placed in: as tall as a dynamic, so it lines up with the dynamics beside it. */
    const val BOX = 1.2f
    const val THICKNESS = 0.12f

    /** The shortest it's drawn, however close its ends are. */
    const val SHORTEST = 1.5f
}

/**
 * Draws [spans] on this line of [measures], clear of the notes and of the dynamics placed by [space], on the side
 * their direction says (below, unless placed above). Each starts just after a dynamic at its start and ends just
 * before one at its end; one running on from the line before, or into the next, opens or closes as far as it has got
 * there. Returns the tap target of each that starts on this line, with the direction it's for.
 */
internal fun StaffDrawer.hairpins(
    plan: LayoutPlan,
    s: Int,
    spans: List<HairpinSpan>,
    measures: List<MeasureGeometry>,
    space: DirectionSpace,
): List<HitTarget> {
    space.catchUp(items)
    val first = measures.first()
    val last = measures.last()
    val lineStart = plan.starts[first.index]
    val lineEnd = plan.starts[last.index + 1]
    val hits = mutableListOf<HitTarget>()
    for (span in spans) {
        val startsHere = span.start.measure >= first.index
        val endsHere = span.end.measure <= last.index
        val left = if (startsHere) {
            startX(plan, s, span, measures.first { it.index == span.start.measure })
        } else {
            first.contentLeft
        }
        val right = if (endsHere) endX(plan, s, span, measures) else last.right - HairpinMetrics.GAP
        val from = if (startsHere) span.startTick else lineStart
        val to = if (endsHere) span.endTick else lineEnd
        val owner = ElementRef.DirectionRef(span.direction.id)
        val bounds = wedge(span, left, maxOf(right, left + HairpinMetrics.SHORTEST), from, to, space, owner)
        if (startsHere) hits += HitTarget(owner, bounds.inflate(Engraving.HIT_SLOP))
    }
    return hits
}

/** Where [span] starts in its first measure [g]: at its moment, or after a dynamic there. */
private fun StaffDrawer.startX(plan: LayoutPlan, s: Int, span: HairpinSpan, g: MeasureGeometry): Float {
    val x = g.xAt(span.start.offset)
    val dynamic = dynamicAt(plan, s, span.start.measure, span.start.offset)
    return if (dynamic == null) x else dynamicBox(dynamic, x).right + HairpinMetrics.GAP
}

/** Where [span] ends on its last line: before a dynamic where it ends, at the note there, or by the barline. */
private fun StaffDrawer.endX(plan: LayoutPlan, s: Int, span: HairpinSpan, measures: List<MeasureGeometry>): Float {
    val g = measures.first { it.index == span.end.measure }
    // A dynamic where it ends may be the next measure's first: at the same moment, past the barline.
    val atNext = MeasureTimes.locate(plan.starts, span.endTick)
    val dynamic = dynamicAt(plan, s, atNext.measure, atNext.offset)
    val dynamicX = measures.firstOrNull { it.index == atNext.measure }?.xAt(atNext.offset)
    return when {
        dynamic != null && dynamicX != null -> dynamicBox(dynamic, dynamicX).left - HairpinMetrics.GAP
        span.end.offset >= plan.starts[g.index + 1] - plan.starts[g.index] -> g.right - HairpinMetrics.GAP
        else -> g.xAt(span.end.offset) - HairpinMetrics.GAP
    }
}

/** The dynamic at [offset] in measure [m] on staff [s], if there's one. */
private fun dynamicAt(plan: LayoutPlan, s: Int, m: Int, offset: Int): DirectionContent.Dynamic? =
    plan.measure(s, m)?.directions?.firstOrNull {
        it.staff == plan.staves[s].staffInPart && it.offset == offset && it.content is DirectionContent.Dynamic
    }?.content as? DirectionContent.Dynamic

/** Where a dynamic at [x] is drawn, side to side. */
private fun dynamicBox(dynamic: DirectionContent.Dynamic, x: Float): Rect {
    val m = Bravura.metrics(dynamicGlyph(dynamic.mark))
    val left = x + Engraving.headWidth / 2 - m.width / 2
    return Rect(left + m.bBoxSW.x, 0f, left + m.bBoxNE.x, 0f)
}

/**
 * Draws [span]'s wedge from [left] to [right], the part of it from tick [from] to [to]: open as far as it has got at
 * each end. Returns its bounds.
 */
private fun StaffDrawer.wedge(
    span: HairpinSpan,
    left: Float,
    right: Float,
    from: Int,
    to: Int,
    space: DirectionSpace,
    owner: ElementRef,
): Rect {
    val above = span.direction.placement == Placement.ABOVE
    val top = space.place(left, right, HairpinMetrics.BOX, above)
    val middle = top + HairpinMetrics.BOX / 2
    val length = (span.endTick - span.startTick).toFloat()
    fun half(tick: Int): Float {
        val got = ((tick - span.startTick) / length).coerceIn(0f, 1f)
        return HairpinMetrics.OPENING / 2 * if (span.hairpin.crescendo) got else 1 - got
    }
    val (a, b) = half(from) to half(to)
    val t = HairpinMetrics.THICKNESS
    line(left, middle - a, right, middle - b, t, owner)
    line(left, middle + a, right, middle + b, t, owner)
    return Rect(left, middle - HairpinMetrics.OPENING / 2, right, middle + HairpinMetrics.OPENING / 2)
}
