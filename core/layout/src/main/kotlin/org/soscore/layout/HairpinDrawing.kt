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

    /** The box it's placed in outside its row: as tall as a dynamic. */
    const val BOX = 1.2f
    const val THICKNESS = 0.12f

    /** How far its middle sits above the row's baseline: halfway up a dynamic's lower-case letters. */
    const val RAISE = 0.55f

    /** The shortest it's drawn, however close its ends are. */
    const val SHORTEST = 1.5f
}

/**
 * The part of [span] on one line, from [left] to [right], covering the ticks [from] to [to]; [startsHere] if it
 * starts on this line.
 */
internal class HairpinPiece(
    val span: HairpinSpan,
    val left: Float,
    val right: Float,
    val from: Int,
    val to: Int,
    val startsHere: Boolean,
)

/**
 * Where each of [spans] goes on this line of [measures], side to side. Each starts just after a dynamic at its start
 * and ends just before one at its end; one running on from the line before, or into the next, runs to the line's edge.
 */
internal fun hairpinPieces(
    plan: LayoutPlan,
    s: Int,
    spans: List<HairpinSpan>,
    measures: List<MeasureGeometry>,
): List<HairpinPiece> {
    val first = measures.first()
    val last = measures.last()
    return spans.map { span ->
        val startsHere = span.start.measure >= first.index
        val endsHere = span.end.measure <= last.index
        val left = if (startsHere) {
            startX(plan, s, span, measures.first { it.index == span.start.measure })
        } else {
            first.contentLeft
        }
        val right = if (endsHere) endX(plan, s, span, measures) else last.right - HairpinMetrics.GAP
        HairpinPiece(
            span,
            left,
            maxOf(right, left + HairpinMetrics.SHORTEST),
            if (startsHere) span.startTick else plan.starts[first.index],
            if (endsHere) span.endTick else plan.starts[last.index + 1],
            startsHere,
        )
    }
}

/**
 * [piece] of a hairpin, for its line's row ([placeRows]): below the staff unless placed above, its middle level with
 * the middle of the dynamics' letters. It opens or closes as far as it has got at each end.
 */
internal fun StaffDrawer.hairpinMark(piece: HairpinPiece): RowMark {
    val owner = ElementRef.DirectionRef(piece.span.direction.id)
    val half = HairpinMetrics.OPENING / 2
    val above = piece.span.direction.placement == Placement.ABOVE
    return RowMark(
        piece.left,
        piece.right,
        HairpinMetrics.RAISE + half,
        half - HairpinMetrics.RAISE,
        above,
        inRow = { baseline -> wedge(piece, baseline - HairpinMetrics.RAISE, owner) },
        outside = { space ->
            val top = space.place(piece.left, piece.right, HairpinMetrics.BOX, above)
            wedge(piece, top + HairpinMetrics.BOX / 2, owner)
        },
    )
}

/** Where [span] starts in its first measure [g]: at its moment, or after a dynamic there. */
private fun startX(plan: LayoutPlan, s: Int, span: HairpinSpan, g: MeasureGeometry): Float {
    val x = g.xAt(span.start.offset)
    val dynamic = dynamicAt(plan, s, span.start.measure, span.start.offset)
    return if (dynamic == null) x else dynamicBox(dynamic, x).right + HairpinMetrics.GAP
}

/** Where [span] ends on its last line: before a dynamic where it ends, at the note there, or by the barline. */
private fun endX(plan: LayoutPlan, s: Int, span: HairpinSpan, measures: List<MeasureGeometry>): Float {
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

/** Draws [piece]'s wedge with its middle at [middle], open as far as it has got at each end. Returns its bounds. */
private fun StaffDrawer.wedge(piece: HairpinPiece, middle: Float, owner: ElementRef): Rect {
    val span = piece.span
    val length = (span.endTick - span.startTick).toFloat()
    fun half(tick: Int): Float {
        val got = ((tick - span.startTick) / length).coerceIn(0f, 1f)
        return HairpinMetrics.OPENING / 2 * if (span.hairpin.crescendo) got else 1 - got
    }
    val (a, b) = half(piece.from) to half(piece.to)
    val t = HairpinMetrics.THICKNESS
    line(piece.left, middle - a, piece.right, middle - b, t, owner)
    line(piece.left, middle + a, piece.right, middle + b, t, owner)
    return Rect(piece.left, middle - HairpinMetrics.OPENING / 2, piece.right, middle + HairpinMetrics.OPENING / 2)
}
