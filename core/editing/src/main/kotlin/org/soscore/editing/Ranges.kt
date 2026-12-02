package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.model.Score

/**
 * Measures [first] to [last] on staves [top] to [bottom], counted down the score from 0 across every part's staves,
 * as indices into the score as it is now.
 */
data class Span(val first: Int, val last: Int, val top: Int, val bottom: Int) {
    val measures: IntRange get() = first..last
    val staves: IntRange get() = top..bottom
}

/** Every staff of the score from the top, as (part, staff). */
internal fun Score.allStaves(): List<Pair<Int, Int>> =
    parts.flatMapIndexed { p, part -> (0 until part.staves).map { p to it } }

/**
 * Ranges of measures: selecting them, extending them, and what they hold. A range is selected as its
 * [ElementRef.RangeRef] first, then every note and rest in it, so edits to notes and rests (changing lengths,
 * pitches, accidentals) change every one in the range.
 */
object Ranges {
    /** The measures and staves [ref] covers in [score], or null if its measures aren't there any more. */
    fun span(score: Score, ref: ElementRef.RangeRef): Span? {
        val measures = score.parts.first().measures
        val a = measures.indexOfFirst { it.id == ref.anchorMeasureId }
        val f = measures.indexOfFirst { it.id == ref.focusMeasureId }
        if (a < 0 || f < 0) return null
        val last = score.allStaves().lastIndex
        val top = minOf(ref.anchorStaff, ref.focusStaff).coerceIn(0, last)
        val bottom = maxOf(ref.anchorStaff, ref.focusStaff).coerceIn(0, last)
        return Span(minOf(a, f), maxOf(a, f), top, bottom)
    }

    /** The range from measure [anchor] on staff [anchorStaff] to measure [focus] on staff [focusStaff]. */
    fun range(score: Score, anchor: Int, focus: Int, anchorStaff: Int, focusStaff: Int): ElementRef.RangeRef {
        val measures = score.parts.first().measures
        return ElementRef.RangeRef(
            measures[anchor.coerceIn(measures.indices)].id,
            measures[focus.coerceIn(measures.indices)].id,
            anchorStaff,
            focusStaff,
        )
    }

    /** [ref] selected, with every note and rest in it after it, or nothing if its measures have gone. */
    fun selection(score: Score, ref: ElementRef.RangeRef): Set<ElementRef> {
        val span = span(score, ref) ?: return emptySet()
        val staves = score.allStaves()
        val selected = linkedSetOf<ElementRef>(ref)
        for (g in span.staves) {
            val (part, staff) = staves[g]
            for (m in span.measures) {
                score.parts[part].measures.getOrNull(m)?.staves?.get(staff)?.events?.forEach { event ->
                    selected += ElementRef.EventRef(event.id)
                }
            }
        }
        return selected
    }

    /** [selection] as it should be in [score] after an edit: a range re-reads what's in it now. */
    fun refreshed(score: Score, selection: Set<ElementRef>): Set<ElementRef> {
        val range = selection.firstOrNull() as? ElementRef.RangeRef ?: return selection
        return selection(score, range)
    }

    /** The whole score, every measure of every staff. */
    fun all(score: Score): Set<ElementRef> {
        val last = score.parts.first().measures.lastIndex
        return selection(score, range(score, 0, last, 0, score.allStaves().lastIndex))
    }

    /**
     * Where [selection] is: its range, or the measure and staff of its first note, rest or sign, or null if it's in
     * no measure.
     */
    fun spanOf(score: Score, selection: Set<ElementRef>): Span? {
        val range = selection.firstOrNull() as? ElementRef.RangeRef
        if (range != null) return span(score, range)
        return selection.firstNotNullOfOrNull { score.spotOf(it) }?.let { spot ->
            val g = score.allStaves().indexOf(spot.part to spot.staff)
            Span(spot.measure, spot.measure, g, g)
        }
    }

    /**
     * [selection] extended [measures] measures right (left if negative) and [staves] staves down (up if negative),
     * or null if there's nothing selected to extend from. A range moves its focus end; a single symbol first becomes
     * the range of its own measure and staff, and then moves.
     */
    fun extended(score: Score, selection: Set<ElementRef>, measures: Int, staves: Int): Set<ElementRef>? {
        val range = selection.firstOrNull() as? ElementRef.RangeRef
        if (range == null) {
            val span = spanOf(score, selection) ?: return null
            return selection(score, range(score, span.first, span.first, span.top, span.top))
        }
        val all = score.parts.first().measures
        val focus = all.indexOfFirst { it.id == range.focusMeasureId }
        val anchor = all.indexOfFirst { it.id == range.anchorMeasureId }
        if (focus < 0 || anchor < 0) return null
        val lastStaff = score.allStaves().lastIndex
        val moved = range(
            score,
            anchor,
            (focus + measures).coerceIn(all.indices),
            range.anchorStaff,
            (range.focusStaff + staves).coerceIn(0, lastStaff),
        )
        return selection(score, moved)
    }

    /** The range from where [from] is to where [to] is, as a tap with Shift, or "Select from here", makes. */
    fun between(score: Score, from: Set<ElementRef>, to: Set<ElementRef>): Set<ElementRef>? {
        val start = (from.firstOrNull() as? ElementRef.RangeRef)?.let { r ->
            span(score, r)?.let { s ->
                val anchor = score.parts.first().measures.indexOfFirst { it.id == r.anchorMeasureId }
                anchor to (if (r.anchorStaff <= r.focusStaff) s.top else s.bottom)
            }
        } ?: spanOf(score, from)?.let { it.first to it.top } ?: return null
        val end = spanOf(score, to) ?: return null
        return selection(score, range(score, start.first, end.first, start.second, end.top))
    }

    /** The range between two cursor positions, as dragging across the page makes. */
    fun between(score: Score, from: InputCursor, to: InputCursor): Set<ElementRef> {
        val staves = score.allStaves()
        val a = staves.indexOf(from.part to from.staff).coerceAtLeast(0)
        val b = staves.indexOf(to.part to to.staff).coerceAtLeast(0)
        return selection(score, range(score, from.measure, to.measure, a, b))
    }
}
