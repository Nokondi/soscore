package org.soscore.layout

import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Placement

/**
 * A dynamic or a piece of a hairpin, for its line's row: where it reaches side to side, and above and below the
 * row's baseline; on which side of the staff; and how to draw it, in the row ([inRow], given the baseline) or, where
 * it would meet a mark already in the row, clear of the row ([outside]). Each returns its bounds.
 */
internal class RowMark(
    val left: Float,
    val right: Float,
    val ascent: Float,
    val descent: Float,
    val above: Boolean,
    val inRow: (baseline: Float) -> Rect,
    val outside: (space: DirectionSpace) -> Rect,
)

/**
 * Draws [marks] in a row on each side of the staff, on one baseline: below the lowest of the staff's notes, stems,
 * ties, slurs and marks anywhere under the row (above the highest, for the row above), so the dynamics and hairpins
 * of a line sit level with each other, clear of everything. Marks go in in the order given, so put dynamics first: a
 * mark that would meet one already in the row goes below it instead (above, for the row above). Returns each mark's
 * bounds, in the order given.
 */
internal fun placeRows(marks: List<RowMark>, space: DirectionSpace): List<Rect> {
    val bounds = arrayOfNulls<Rect>(marks.size)
    for (above in listOf(false, true)) {
        val side = marks.indices.filter { marks[it].above == above }
        val (inRow, outside) = side.fold(listOf<Int>() to listOf<Int>()) { (inRow, outside), i ->
            val meets = inRow.any { marks[it].left < marks[i].right && marks[i].left < marks[it].right }
            if (meets) inRow to outside + i else inRow + i to outside
        }
        if (inRow.isEmpty()) continue
        val baseline = space.row(
            inRow.minOf { marks[it].left },
            inRow.maxOf { marks[it].right },
            inRow.maxOf { marks[it].ascent },
            inRow.maxOf { marks[it].descent },
            above,
        )
        inRow.forEach { bounds[it] = marks[it].inRow(baseline) }
        outside.forEach { bounds[it] = marks[it].outside(space) }
    }
    return bounds.map { checkNotNull(it) }
}

/** A text, tempo or dynamic [direction] met while drawing a line: at [x], its tap target to go in at [at]. */
internal class PendingDirection(val direction: Direction, val x: Float, val at: Int)

/**
 * Draws staff [s]'s directions on this line of [measures] once its notes, ties and slurs are: its dynamics and
 * [hairpins] in their row ([placeRows]), then text and tempo marks clear of them and of each other, on a page [width]
 * across. Puts the tap target of each of [pending] at its place in reading order, just before the notes it falls on.
 * Returns the tap targets of the hairpins that start on this line, for the caller to put in reading order.
 */
internal fun StaffDrawer.lineDirections(
    plan: LayoutPlan,
    s: Int,
    pending: List<PendingDirection>,
    hairpins: List<HairpinSpan>,
    measures: List<MeasureGeometry>,
    width: Float,
): List<HitTarget> {
    val space = DirectionSpace(0f, width).apply { catchUp(items) }
    val (unsorted, others) = pending.partition { it.direction.content is DirectionContent.Dynamic }
    val dynamics = unsorted.sortedBy { it.x }
    val pieces = hairpinPieces(plan, s, hairpins, measures)
    val marks = dynamics.map { p ->
        val mark = (p.direction.content as DirectionContent.Dynamic).mark
        dynamicMark(mark, p.x, p.direction.placement == Placement.ABOVE, ElementRef.DirectionRef(p.direction.id))
    } + pieces.map { hairpinMark(it) }
    val bounds = placeRows(marks, space)
    space.catchUp(items)

    val targets = HashMap<PendingDirection, HitTarget>()
    dynamics.forEachIndexed { i, p ->
        targets[p] = HitTarget(ElementRef.DirectionRef(p.direction.id), bounds[i].inflate(Engraving.HIT_SLOP))
    }
    others.forEach { targets[it] = direction(it.direction, it.x, space) }
    // Inserting from the last keeps the earlier places valid, and directions at the same beat in their own order.
    pending.withIndex()
        .sortedWith(compareBy({ it.value.at }, { it.value.direction.offset }, { it.index }))
        .asReversed()
        .forEach { (_, p) -> hits.add(p.at, targets.getValue(p)) }

    return pieces.withIndex().filter { it.value.startsHere }.map { (i, piece) ->
        val bound = bounds[dynamics.size + i]
        HitTarget(ElementRef.DirectionRef(piece.span.direction.id), bound.inflate(Engraving.HIT_SLOP))
    }
}
