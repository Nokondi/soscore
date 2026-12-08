package org.soscore.layout

import org.soscore.model.DirectionContent
import org.soscore.model.MeasureTimes

/** Sizes of pedal marks, in staff spaces. */
private object PedalMetrics {
    /** Gap between a pedal mark and what's above it, and the least distance below the staff. */
    const val GAP = 0.6f
    const val BELOW_STAFF = 2f

    /** "Ped." and "*": their size, and how far the line starts after "Ped.". */
    const val TEXT_SIZE = 1.8f
    const val SIGN_WIDTH = 2.4f
    const val STAR_WIDTH = 0.8f

    /** The line: its thickness, and how tall its hooks are. */
    const val THICKNESS = 0.12f
    const val HOOK = 1f

    /** How far along the line a change's notch rises and falls. */
    const val NOTCH = 0.5f
}

/**
 * Draws [spans], the pedals on staff [s] that this line of [measures] shows some of, under everything else of the
 * staff drawn so far, the page [width] across: "Ped." where it goes down, and a line to its end with a hook up, or
 * "*" where it comes up. One running on from the line before, or into the next, runs to the line's edge. Returns
 * each one's tap target, for the caller to put in reading order.
 */
internal fun StaffDrawer.pedals(
    plan: LayoutPlan,
    s: Int,
    spans: List<HairpinSpan>,
    measures: List<MeasureGeometry>,
    width: Float,
): List<HitTarget> {
    if (spans.isEmpty()) return emptyList()
    val pieces = pedalPieces(plan, spans, measures)
    val outline = Skyline(width).apply { addAll(items) }
    // One level for the line's pedals, so a change meets its next pedal; clear of everything above each.
    val lowest = pieces.maxOf { outline.bottom(it.left, it.right) ?: y(Staff.BOTTOM_LINE) }
    val baseline = maxOf(lowest, y(Staff.BOTTOM_LINE) + PedalMetrics.BELOW_STAFF) + PedalMetrics.GAP +
        PedalMetrics.TEXT_SIZE * TextMetrics.ASCENT
    val top = baseline - PedalMetrics.HOOK
    // Where one pedal comes up as the next goes down: a change, drawn as a notch in a line.
    val all = plan.pedalSpans[s]
    val downs = all.map { it.startTick }.toSet()
    val ups = all.map { it.endTick }.toSet()
    return pieces.map { piece ->
        val pedal = piece.span.direction.content as DirectionContent.Pedal
        val owner = ElementRef.DirectionRef(piece.span.direction.id)
        val endsHere = piece.to == piece.span.endTick
        val changedIn = pedal.line && piece.startsHere && piece.span.startTick in ups
        val changedOut = pedal.line && endsHere && piece.span.endTick in downs
        var left = piece.left
        if (pedal.sign && piece.startsHere && !changedIn) {
            items +=
                LayoutItem.TextItem(
                    "Ped.",
                    left,
                    baseline,
                    PedalMetrics.TEXT_SIZE,
                    TextAlign.LEFT,
                    owner,
                    TextStyle.ITALIC,
                )
            left += PedalMetrics.SIGN_WIDTH
        }
        val right = maxOf(left, piece.right)
        when {
            pedal.line -> pedalLine(
                PedalLine(left, right, baseline, !pedal.sign && piece.startsHere, endsHere),
                changedIn,
                changedOut,
                owner,
            )

            endsHere ->
                items +=
                    LayoutItem.TextItem(
                        "*",
                        piece.right - PedalMetrics.STAR_WIDTH,
                        baseline,
                        PedalMetrics.TEXT_SIZE,
                        TextAlign.LEFT,
                        owner,
                    )
        }
        HitTarget(owner, Rect(piece.left, top, right, baseline).inflate(Engraving.HIT_SLOP))
    }
}

/**
 * Where each of [spans] goes on this line of [measures], side to side: from the moment it goes down to the moment it
 * comes up, each at the note or rest there ([pedalX]), so a pedal ending where the next starts meets it at one point.
 * One running on from the line before, or into the next, runs to the line's edge. Unlike a hairpin's, its ends
 * don't make room for dynamics: it's drawn below them.
 */
private fun pedalPieces(
    plan: LayoutPlan,
    spans: List<HairpinSpan>,
    measures: List<MeasureGeometry>,
): List<HairpinPiece> {
    val first = measures.first()
    val last = measures.last()
    val lineEnd = plan.starts[last.index + 1]
    return spans.map { span ->
        val startsHere = span.start.measure >= first.index
        val endsHere = span.endTick <= lineEnd
        HairpinPiece(
            span,
            if (startsHere) pedalX(plan, span.startTick, measures) ?: first.contentLeft else first.contentLeft,
            if (endsHere) pedalX(plan, span.endTick, measures) ?: last.right else last.right,
            if (startsHere) span.startTick else plan.starts[first.index],
            if (endsHere) span.endTick else lineEnd,
            startsHere,
        )
    }
}

/**
 * Where a pedal goes down or comes up at [tick], on a line of [measures]: at the note or rest there, or where one
 * would be. At a barline, that's the next measure's first, if it's on the line; null if it's past the line's end.
 */
private fun pedalX(plan: LayoutPlan, tick: Int, measures: List<MeasureGeometry>): Float? {
    val at = MeasureTimes.locate(plan.starts, tick)
    return measures.firstOrNull { it.index == at.measure }?.xAt(at.offset)
}

/**
 * A pedal's line on one line of music, from [left] to [right] at [baseline]: with a hook up at its start if it
 * [hooksIn] (drawn without "Ped."), and at its end if it [endsHere].
 */
private class PedalLine(
    val left: Float,
    val right: Float,
    val baseline: Float,
    val hooksIn: Boolean,
    val endsHere: Boolean,
)

/** Draws [p], notched where a pedal [changedIn] to it, or it [changedOut] to the next. */
private fun StaffDrawer.pedalLine(p: PedalLine, changedIn: Boolean, changedOut: Boolean, owner: ElementRef) {
    val top = p.baseline - PedalMetrics.HOOK
    val t = PedalMetrics.THICKNESS
    val from = if (changedIn) p.left + PedalMetrics.NOTCH else p.left
    val to = if (changedOut) p.right - PedalMetrics.NOTCH else p.right
    when {
        changedIn -> line(p.left, top, from, p.baseline, t, owner)
        p.hooksIn -> line(p.left, top, p.left, p.baseline, t, owner)
    }
    line(from, p.baseline, maxOf(from, to), p.baseline, t, owner)
    when {
        changedOut -> line(to, p.baseline, p.right, top, t, owner)
        p.endsHere -> line(p.right, p.baseline, p.right, top, t, owner)
    }
}
