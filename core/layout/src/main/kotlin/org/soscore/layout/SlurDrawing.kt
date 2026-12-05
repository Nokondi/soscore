package org.soscore.layout

import org.soscore.model.ElementId

/** Shapes of slurs, in staff spaces. */
private object SlurMetrics {
    /** Gap between a slur's end and the notehead or stem it starts or ends by. */
    const val GAP = 0.5f

    /** Least room between a slur and the notes, stems, beams and marks under it. */
    const val CLEAR = 0.4f

    /** How high a slur bows, as a fraction of its length, within these limits, before it's raised to clear. */
    const val BOW = 0.1f
    const val MIN_HEIGHT = 0.6f
    const val MAX_HEIGHT = 2.5f

    /** The most a long slur bows to clear what's under it, as a fraction of its length. */
    const val MOST_BOW = 0.25f

    /** Thickness at a slur's middle; it tapers to a point at each end. */
    const val THICKNESS = 0.2f

    /** How far from an end a point counts as lying under the slur's middle, for working out its height. */
    const val EDGE = 0.1f

    /** Gap between a slur running past the staff on a line it neither starts nor ends on, and the staff. */
    const val PAST_STAFF = 1f
}

/**
 * Draws [spans], the slurs on this staff that this line shows some of, once its notes, beams and ties are drawn: the
 * shortest first, so a longer one around it keeps clear of it. A slur starting or ending on another line runs to
 * [lineEnd] or from [lineStart].
 */
internal fun StaffDrawer.slurs(spans: List<SlurSpan>, lineStart: Float, lineEnd: Float) {
    for (span in spans.sortedBy { it.inner.size }) {
        val from = end(span.slur.from, span.above)
        val to = end(span.slur.to, span.above)
        val past = if (span.above) {
            y(Staff.TOP_LINE) - SlurMetrics.PAST_STAFF
        } else {
            y(Staff.BOTTOM_LINE) + SlurMetrics.PAST_STAFF
        }
        val (x1, y1) = from ?: (lineStart to (to?.second ?: past))
        val (x2, y2) = to ?: (lineEnd to (from?.second ?: past))
        slur(x1, y1, x2, y2, span)
    }
}

/** Where a slur [above] or below starts or ends at event [id]: by its stem's tip, or its outermost notehead. */
private fun StaffDrawer.end(id: ElementId, above: Boolean): Pair<Float, Float>? {
    val mine = items.filter { it.owner?.let(::eventOf) == id }
    if (mine.isEmpty()) return null
    val outer = if (above) mine.minBy { it.box().top } else mine.maxBy { it.box().bottom }
    val box = outer.box()
    val x = if (outer is LayoutItem.LineItem) outer.x1 else (box.left + box.right) / 2
    val y = if (above) box.top - SlurMetrics.GAP else box.bottom + SlurMetrics.GAP
    return x to y
}

/**
 * A slur from ([x1], [y1]) to ([x2], [y2]), bowing high enough to clear what's under it: up to a quarter of its length
 * high (at least [SlurMetrics.MAX_HEIGHT]); past that, the end nearer what's in the way is raised (or lowered) too.
 */
private fun StaffDrawer.slur(x1: Float, y1: Float, x2: Float, y2: Float, span: SlurSpan) {
    val length = x2 - x1
    if (length <= 0f) return
    val up = span.above
    // What it has to clear: its inner notes and their marks, and the beams, ledger lines, tuplet marks and shorter
    // slurs drawn without an owner, between its ends.
    val under = items.filter { item ->
        val owner = item.owner
        if (owner == null) item !is LayoutItem.TextItem else eventOf(owner) in span.inner
    }.map { it.box() }.filter { it.right > x1 && it.left < x2 }
    val most = maxOf(SlurMetrics.MAX_HEIGHT, length * SlurMetrics.MOST_BOW)
    var height = (length * SlurMetrics.BOW).coerceIn(SlurMetrics.MIN_HEIGHT, SlurMetrics.MAX_HEIGHT)
    // How far each end moves away from the notes, beyond where it starts.
    var lift1 = 0f
    var lift2 = 0f
    val points = under.flatMap { box -> listOf(box.left, (box.left + box.right) / 2, box.right).map { it to box } }
    for ((x, box) in points) {
        val u = ((x - x1) / length).coerceIn(SlurMetrics.EDGE, 1 - SlurMetrics.EDGE)
        // How far past the line between the ends the curve must reach here, away from the notes.
        val line = y1 + (y2 - y1) * u
        val reach = (if (up) line - (box.top - SlurMetrics.CLEAR) else (box.bottom + SlurMetrics.CLEAR) - line) -
            (lift1 * (1 - u) + lift2 * u)
        val bow = 4 * u * (1 - u)
        if (reach <= height * bow) continue
        height = minOf(reach / bow, most)
        val short = reach - height * bow
        if (short > 0f) if (u < HALF) lift1 += short / (1 - u) else lift2 += short / u
    }
    val sign = if (up) -1f else 1f
    items += LayoutItem.CurveItem(
        x1,
        y1 + sign * lift1,
        x2,
        y2 + sign * lift2,
        sign * height,
        SlurMetrics.THICKNESS,
        null,
    )
}

private const val HALF = 0.5f

/** The event a drawn item belongs to, if it belongs to one. */
private fun eventOf(ref: ElementRef): ElementId? = when (ref) {
    is ElementRef.NoteRef -> ref.eventId
    is ElementRef.EventRef -> ref.eventId
    else -> null
}
