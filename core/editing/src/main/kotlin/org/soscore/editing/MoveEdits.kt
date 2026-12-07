package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.layout.TupletNames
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
        val result = try {
            swap(pieces, a, b)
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

/**
 * Swaps [a] and the event after it, [b], in [pieces]. In a tuplet, the two swap within it.
 *
 * @throws UnwritableLength, saying why, if one is in a tuplet and the other outside it.
 */
private fun swap(pieces: MutableList<Piece>, a: Event, b: Event) {
    val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == a.id }
    if (i >= 0 && (pieces.getOrNull(i + 1) as? Fixed)?.event?.id == b.id) {
        pieces[i] = pieces[i + 1].also { pieces[i + 1] = pieces[i] }
        return
    }
    val k = pieces.indexOfFirst { p -> p is Bundle && p.events.any { it.id == a.id } && p.events.any { it.id == b.id } }
    if (k < 0) {
        val name = (a.duration.tuplet ?: b.duration.tuplet)?.let(TupletNames::of) ?: "tuplet"
        throw UnwritableLength("It can't swap places across the edge of a $name.")
    }
    val events = (pieces[k] as Bundle).events.toMutableList()
    val e = events.indexOfFirst { it.id == a.id }
    events[e] = events[e + 1].also { events[e + 1] = events[e] }
    pieces[k] = Bundle(events)
}

/** This event with none of its notes tied to the next. */
internal fun Event.untied(): Event = when (this) {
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
        val (pasted, ticks) = copyOver(old, oldTicks, ids)
        val untied = mutableMapOf<ElementId, Event>()
        if (old is NoteEvent) untiedInto(at, old.notes.map { it.pitch }.toSet(), untied)
        val clean = score.replacingEvents(untied)
        val result = try {
            if (old.duration.tuplet != null) {
                clean.withLength(at, pasted, ticks, ids, replacing = old.id)
            } else {
                clean.changed(place.part, place.staff, place.measure, ids) { pieces ->
                    val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == old.id }
                    pieces[i] = Fixed(pasted, ticks)
                    Change(i, ticks - oldTicks)
                }
            }
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val selected = if (pasted is NoteEvent) ElementRef.NoteRef(pasted.id, 0) else ElementRef.EventRef(pasted.id)
        return EditResult.Done(result.score, setOf(selected), "Pasted${consequences(result, pasted.id)}")
    }

    /**
     * The copy to paste over [old], which takes [oldTicks], and how many ticks it takes. It keeps everything but its
     * ID and ties (its stem, for one). Pasted in a tuplet, it's in the tuplet; elsewhere, a copy from one is a plain
     * note or rest. A copied measure rest fills whatever it's pasted over, keeping its fermata: in a tuplet, with the
     * tuplet's own length, as the played ticks would make it a plain length that doesn't fit the tuplet.
     */
    private fun copyOver(old: Event, oldTicks: Int, ids: IdSource): Pair<Event, Int> {
        val length = old.duration.tuplet?.let { runCatching { copied.duration.plain.copy(tuplet = it) }.getOrNull() }
            ?: copied.duration.plain
        return when (copied) {
            is NoteEvent -> copied.copy(
                id = ids.next(),
                notes = copied.notes.map { it.copy(tiedToNext = false) },
                duration = length,
                slurTo = null,
            ) to length.ticks

            is RestEvent -> if (copied.fullMeasure) {
                val over = old.duration.takeIf { it.tuplet != null } ?: Lengths.tied(oldTicks)?.first() ?: old.duration
                copied.copy(id = ids.next(), duration = over, fullMeasure = false) to oldTicks
            } else {
                copied.copy(id = ids.next(), duration = length) to length.ticks
            }
        }
    }
}
