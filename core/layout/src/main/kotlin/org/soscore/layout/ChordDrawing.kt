package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.ElementId

/**
 * Draws staff [s]'s chord symbols on this line of [measures], a page [width] across: above the staff, every one on
 * the line on one baseline, above the highest of what's drawn so far, as lead sheets set them; each starting at the
 * note at its moment, or where its moment falls between notes ([ChordText]). Returns their tap targets, for the
 * caller to put in reading order ([placeChords]).
 */
internal fun StaffDrawer.chordSymbols(
    plan: LayoutPlan,
    s: Int,
    measures: List<MeasureGeometry>,
    width: Float,
): List<ChordHit> {
    val staffInPart = plan.staves[s].staffInPart
    val chords = measures.flatMap { g ->
        plan.measure(s, g.index)?.directions.orEmpty()
            .filter { it.staff == staffInPart && it.content is ChordSymbol }
            .map { d -> Triple(d, g.xAt(d.offset), plan.starts[g.index] + d.offset) }
    }
    if (chords.isEmpty()) return emptyList()
    val outline = Skyline(width).apply { addAll(items) }
    val topLine = y(Staff.TOP_LINE)
    val highest = minOf(outline.top(measures.first().contentLeft, measures.last().right) ?: topLine, topLine)
    val baseline = minOf(highest - ChordMetrics.GAP, topLine - ChordMetrics.ABOVE_STAFF) -
        ChordMetrics.SIZE * TextMetrics.DESCENT
    return chords.map { (d, x, tick) ->
        val owner = ElementRef.DirectionRef(d.id)
        val chord = d.content as ChordSymbol
        var at = x
        for (piece in ChordText.pieces(chord)) {
            val raise = if (piece.small) ChordMetrics.RAISE else 0f
            when (piece) {
                is ChordPiece.Words ->
                    items +=
                        TextItem(piece.text, at, baseline - raise, ChordPiece.size(piece.small), TextAlign.LEFT, owner)

                is ChordPiece.Accidental -> {
                    val lift = ChordMetrics.ACCIDENTAL_RAISE * if (piece.small) ChordMetrics.SMALL else 1f
                    val x0 = at + ChordMetrics.SIGN_PAD
                    glyph(piece.glyph, x0, baseline - raise - lift, owner, hit = false, scale = piece.scale)
                }
            }
            at += piece.width
        }
        val top = baseline - ChordMetrics.SIZE * TextMetrics.ASCENT - ChordMetrics.RAISE
        val bounds = Rect(x, top, at, baseline + ChordMetrics.SIZE * TextMetrics.DESCENT)
        ChordHit(tick, HitTarget(owner, bounds.inflate(Engraving.HIT_SLOP)))
    }
}

/**
 * Puts each of [chords] in [hits], staff [s]'s tap targets, in reading order: after the notes at its moment (and
 * their marks and words), before the first note or rest after it.
 */
internal fun placeChords(hits: MutableList<HitTarget>, chords: List<ChordHit>, plan: LayoutPlan, s: Int) {
    if (chords.isEmpty()) return
    val staffInPart = plan.staves[s].staffInPart
    val at = HashMap<ElementId, Int>()
    plan.staves[s].part.measures.forEachIndexed { m, measure ->
        var t = plan.starts[m]
        for (e in measure.staves[staffInPart].events) {
            at[e.id] = t
            t += e.duration.ticks
        }
    }
    for (chord in chords.sortedByDescending { it.tick }) {
        val after = hits.indexOfFirst { h ->
            val id = when (val r = h.ref) {
                is ElementRef.NoteRef -> r.eventId
                is ElementRef.EventRef -> r.eventId
                is ElementRef.GraceRef -> r.eventId
                is ElementRef.LyricRef -> r.eventId
                else -> null
            }
            id != null && (at[id] ?: -1) > chord.tick
        }
        if (after < 0) hits += chord.hit else hits.add(after, chord.hit)
    }
}
