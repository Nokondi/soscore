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
 * their marks and words), before the first thing after it: a note or rest, a mark, its measure's barline, or the next
 * measure's clef, key or time change.
 */
internal fun placeChords(hits: MutableList<HitTarget>, chords: List<ChordHit>, plan: LayoutPlan, s: Int) {
    if (chords.isEmpty()) return
    val moments = Moments(plan, s)
    for (chord in chords.sortedByDescending { it.tick }) {
        val after = hits.indexOfFirst { (moments.of(it.ref) ?: -1) > chord.tick }
        if (after < 0) hits += chord.hit else hits.add(after, chord.hit)
    }
}

/** When each of staff [s]'s tap targets comes, in ticks from the start of the score, or null if it has no moment. */
private class Moments(plan: LayoutPlan, s: Int) {
    private val events = HashMap<ElementId, Int>()
    private val directions = HashMap<ElementId, Int>()
    private val measures = HashMap<ElementId, IntRange>()

    init {
        val staffInPart = plan.staves[s].staffInPart
        plan.staves[s].part.measures.forEachIndexed { m, measure ->
            val start = plan.starts[m]
            var t = start
            for (e in measure.staves[staffInPart].events) {
                events[e.id] = t
                t += e.duration.ticks
            }
            measure.directions.forEach { directions[it.id] = start + it.offset }
            measures[measure.id] = start..t
        }
    }

    fun of(ref: ElementRef): Int? = when (ref) {
        is ElementRef.NoteRef -> events[ref.eventId]
        is ElementRef.EventRef -> events[ref.eventId]
        is ElementRef.GraceRef -> events[ref.eventId]
        is ElementRef.LyricRef -> events[ref.eventId]
        is ElementRef.DirectionRef -> directions[ref.directionId]
        is ElementRef.BarlineRef -> measures[ref.measureId]?.let { if (ref.start) it.first else it.last }
        is ElementRef.AttributeRef -> measures[ref.measureId]?.first
        is ElementRef.EndingRef -> measures[ref.measureId]?.first
        else -> null
    }
}
