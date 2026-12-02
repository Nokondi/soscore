package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score

/**
 * Moving notes and rests along their staff, and putting a copied one in place of another: what dragging sideways,
 * `Alt+←/→`, and paste do.
 */
object MoveEdits {
    /** Swaps the selected note or rest with the one after it on its staff, across a barline too. */
    val swapNext: Edit = Swap(1)

    /** Swaps the selected note or rest with the one before it. */
    val swapPrevious: Edit = Swap(-1)

    /**
     * Puts a copy of [copied] in place of the selected note or rest, with a new ID and no ties. Longer, it takes the
     * time of the rests after it, or the music after it moves along; shorter, it leaves rests (see [changed]).
     */
    fun paste(copied: Event): Edit = Paste(copied)
}

/**
 * Swaps the selected event with its neighbour [by] places along the staff. Each keeps its length, so they swap
 * places in time; across a barline, both measures are rebalanced, so a note that no longer fits is tied over. Ties
 * into, out of and between the two are removed: they'd join different notes now.
 */
private class Swap(private val by: Int) : Edit {
    override val name = if (by > 0) "Swap with next" else "Swap with previous"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val at = selectedEvents(score.staffLines(), selection).firstOrNull()
            ?: return EditResult.Refused(LengthEdits.SELECT_A_NOTE_OR_REST)
        val other = at.line.events.getOrNull(at.position + by)
            ?: return EditResult.Refused("There's nothing ${if (by > 0) "after" else "before"} it to swap with.")
        val first = minOf(at.position, at.position + by)
        val (firstPlace, a) = at.line.events[first]
        val (secondPlace, b) = at.line.events[first + 1]

        // Ties into the pair from the note before, and out of both, no longer join the same notes.
        val untied = mutableMapOf<ElementId, Event>()
        if (a is NoteEvent) untiedInto(EventAt(at.line, first), a.notes.map { it.pitch }.toSet(), untied)
        untied[a.id] = a.untied()
        untied[b.id] = b.untied()
        val clean = score.replacingEvents(untied)

        val pieces = clean.pieces(firstPlace.part, firstPlace.staff, firstPlace.measure, secondPlace.measure + 1)
            .toMutableList()
        val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == a.id }
        pieces[i] = pieces[i + 1].also { pieces[i + 1] = pieces[i] }
        val result = try {
            clean.rebalanced(
                firstPlace.part,
                firstPlace.staff,
                firstPlace.measure,
                pieces,
                ids,
                secondPlace.measure + 1,
            )
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val tied = if (at.event.id in result.split || other.second.id in result.split) ". Tied over the barline" else ""
        return EditResult.Done(result.score, selection, "Swapped with the ${if (by > 0) "next" else "previous"}$tied")
    }
}

private fun Event.untied(): Event = when (this) {
    is NoteEvent -> copy(notes = notes.map { it.copy(tiedToNext = false) })
    is RestEvent -> this
}

private class Paste(private val copied: Event) : Edit {
    override val name = "Paste"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val at = selectedEvents(score.staffLines(), selection).firstOrNull()
            ?: return EditResult.Refused(LengthEdits.SELECT_A_NOTE_OR_REST)
        val place = at.place
        val old = at.event
        val oldTicks = if (old is RestEvent && old.fullMeasure) {
            score.capacity(place.part, place.measure, place.staff)
        } else {
            old.duration.ticks
        }
        // The copy keeps everything but its ID and ties (its stem, for one); a copied measure rest fills whatever it's
        // pasted over.
        val (pasted, ticks) = when (copied) {
            is NoteEvent -> copied.copy(id = ids.next(), notes = copied.notes.map { it.copy(tiedToNext = false) }) to
                copied.duration.ticks

            is RestEvent -> if (copied.fullMeasure) {
                RestEvent(ids.next(), Lengths.tied(oldTicks)?.first() ?: old.duration) to oldTicks
            } else {
                copied.copy(id = ids.next()) to copied.duration.ticks
            }
        }
        val untied = mutableMapOf<ElementId, Event>()
        if (old is NoteEvent) untiedInto(at, old.notes.map { it.pitch }.toSet(), untied)
        val clean = score.replacingEvents(untied)
        val result = try {
            clean.changed(place.part, place.staff, place.measure, ids) { pieces ->
                val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == old.id }
                pieces[i] = Fixed(pasted, ticks)
                Change(i, ticks - oldTicks)
            }
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val selected = if (pasted is NoteEvent) ElementRef.NoteRef(pasted.id, 0) else ElementRef.EventRef(pasted.id)
        return EditResult.Done(result.score, setOf(selected), "Pasted${consequences(result, pasted.id)}")
    }
}
