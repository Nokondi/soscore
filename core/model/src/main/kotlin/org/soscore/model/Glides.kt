package org.soscore.model

/** A glide from the note or chord [from] to [to], the next on its staff: a glissando or a slide ([kind]). */
data class GlideSpan(val from: NoteEvent, val to: NoteEvent, val kind: Glide) {
    /**
     * The notes it joins, by their index in each chord: from the lowest of each up, as far as both have notes, so a
     * chord glides note by note.
     */
    val pairs: List<Pair<Int, Int>>
        get() = byPitch(from).zip(byPitch(to))

    private fun byPitch(event: NoteEvent) = event.notes.indices.sortedBy { event.notes[it].pitch.midi }
}

/**
 * Which glides a staff has, in one place, so that what's drawn, played, spoken and saved agree: one from each note or
 * chord with a glide whose next event on the staff, across a barline too, is a note or chord. One whose next event is
 * a rest, or that ends the staff, isn't there.
 */
object Glides {
    /** The glides among [events], one staff's events in order across its measures. */
    fun of(events: List<Event>): List<GlideSpan> = events.zipWithNext().mapNotNull { (a, b) ->
        val kind = (a as? NoteEvent)?.glide ?: return@mapNotNull null
        (b as? NoteEvent)?.let { GlideSpan(a, it, kind) }
    }

    /** The glides on staff [staff] of [part]. */
    fun of(part: Part, staff: Int): List<GlideSpan> = of(part.measures.flatMap { it.staves[staff].events })
}
