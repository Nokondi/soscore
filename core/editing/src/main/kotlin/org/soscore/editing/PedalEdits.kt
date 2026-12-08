package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.MeasureTimes
import org.soscore.model.Score

/**
 * The piano's sustain pedal, held from a note to the end of its measure, or across a selected range, then lengthened
 * and shortened a note at a time, as a hairpin is.
 */
object PedalEdits {
    /**
     * Adds a pedal drawn with a [line], "Ped." ([sign]), or both: under the note at [at] (Add mode) or the selected
     * one, to the end of its measure, or under a selected range, on its lowest staff.
     */
    fun add(line: Boolean, sign: Boolean, at: InputCursor? = null): Edit = PedalAdd(line, sign, at)

    /** Lengthening and shortening the selected pedal, a note at a time. */
    val lengthen: Edit = HairpinEdits.lengthen("pedal")
    val shorten: Edit = HairpinEdits.shorten("pedal")

    /** The edits offered for a selected pedal. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> =
        if (selected(score, selection) != null) listOf(lengthen, shorten) else emptyList()

    /**
     * Whether a pedal held over [ticks] (in the score's time) on staff [staff] of [part] would overlap another there,
     * other than [except]. One ending where the next starts doesn't: that's a change. Only one pedal is down at a time,
     * as MusicXML (and the reader) pair a staff's pedals one at a time.
     */
    internal fun overlaps(score: Score, part: Int, staff: Int, ticks: IntRange, except: ElementId? = null): Boolean {
        val starts = MeasureTimes.starts(score)
        return score.parts[part].measures.withIndex().any { (m, measure) ->
            measure.directions.any { d ->
                val pedal = d.content as? DirectionContent.Pedal
                val from = starts[m] + d.offset
                pedal != null && d.staff == staff && d.id != except &&
                    from < ticks.last + 1 && ticks.first < from + pedal.length
            }
        }
    }

    internal const val REACHES_NEXT = "It reaches the next pedal already. Shorten or delete that one first."

    /** The selected pedal, if one is. */
    fun selected(score: Score, selection: Set<ElementRef>): DirectionContent.Pedal? = selection
        .firstNotNullOfOrNull { (it as? ElementRef.DirectionRef)?.directionId }
        ?.let { score.findDirection(it)?.direction?.content as? DirectionContent.Pedal }
}

/** See [PedalEdits.add]. */
private class PedalAdd(private val line: Boolean, private val sign: Boolean, private val at: InputCursor?) : Edit {
    override val name = "Add pedal"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val starts = MeasureTimes.starts(score)
        val (spot, length) = where(score, selection, starts) ?: return EditResult.Refused(SELECT)
        val from = starts[spot.measure] + spot.tick
        if (PedalEdits.overlaps(score, spot.part, spot.staff, from until from + length)) {
            return EditResult.Refused("There's a pedal there already. Lengthen, shorten or delete it instead.")
        }
        val direction = Direction(ids.next(), spot.tick, DirectionContent.Pedal(length, line, sign), spot.staff)
        val edited = score.withMeasure(spot.part, spot.measure) { m ->
            m.copy(directions = (m.directions + direction).sortedBy { it.offset })
        }
        return EditResult.Done(edited, setOf(ElementRef.DirectionRef(direction.id)), "Added")
    }

    /** Where the pedal goes down, and how long it's held. */
    private fun where(score: Score, selection: Set<ElementRef>, starts: List<Int>): Pair<Spot, Int>? {
        if (at == null && selection.firstOrNull() is ElementRef.RangeRef) {
            val span = Ranges.spanOf(score, selection) ?: return null
            val (part, staff) = score.allStaves()[span.bottom]
            return Spot(part, staff, span.first, 0) to starts[span.last + 1] - starts[span.first]
        }
        val spot = if (at != null) {
            Cursors.valid(score, at).let { Spot(it.part, it.staff, it.measure, it.tick) }
        } else {
            selection.firstOrNull { it is ElementRef.NoteRef || it is ElementRef.EventRef }?.let { score.spotOf(it) }
        } ?: return null
        val length = starts[spot.measure + 1] - starts[spot.measure] - spot.tick
        return if (length > 0) spot to length else null
    }

    private companion object {
        const val SELECT = "Select a note, or measures, to put the pedal under."
    }
}
