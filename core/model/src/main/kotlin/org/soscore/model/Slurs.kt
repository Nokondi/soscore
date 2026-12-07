package org.soscore.model

/** A slur from the note or chord [from] to the later one [to], on one staff. */
data class Slur(val from: ElementId, val to: ElementId)

/**
 * Which slurs a staff has, in one place, so that what's drawn, played, spoken and saved agree. A slur is kept where
 * its note's [NoteEvent.slurTo] names a note or chord later on the same staff. Slurs may nest (a short slur inside a
 * phrase's) or follow on from the note another ends on, but not cross: one starting inside another and ending after
 * it is left out. A slur whose end has gone (turned into a rest, or deleted) is simply not there.
 */
object Slurs {
    /** The slurs among [events], one staff's events in order across its measures, in the order they start. */
    fun of(events: List<Event>): List<Slur> {
        val index = HashMap<ElementId, Int>(events.size)
        events.forEachIndexed { i, e -> index[e.id] = i }
        val slurs = mutableListOf<Slur>()
        // The spans of the slurs kept so far that are still open where the next one starts, innermost last.
        val open = ArrayDeque<IntRange>()
        events.forEachIndexed { i, e ->
            val to = (e as? NoteEvent)?.slurTo ?: return@forEachIndexed
            val end = index[to] ?: return@forEachIndexed
            if (end <= i || events[end] !is NoteEvent) return@forEachIndexed
            while (open.isNotEmpty() && open.last().last <= i) open.removeLast()
            if (open.isNotEmpty() && end > open.last().last) return@forEachIndexed
            slurs += Slur(e.id, to)
            open.addLast(i..end)
        }
        return slurs
    }

    /** The slurs on staff [staff] of [part]. */
    fun of(part: Part, staff: Int): List<Slur> = of(part.measures.flatMap { it.staves[staff].events })
}
