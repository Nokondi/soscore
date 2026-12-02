package org.soscore.editing

import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * This score with the ties of the events [ids], and of the notes tied on from them, taken off where the next event
 * no longer has the tied pitch: a note made shorter leaves a rest between it and the note it was tied to.
 */
internal fun Score.untiedWhereBroken(ids: List<ElementId>): Score {
    val lines = staffLines()
    val changes = mutableMapOf<ElementId, Event>()
    for (id in ids) {
        var at = lines.event(id)
        while (at != null) at = untieIfBroken(at, changes)
    }
    return if (changes.isEmpty()) this else replacingEvents(changes)
}

/**
 * Adds to [changes] the note at [at] without its ties to pitches the next event lacks, if it has any; returns the
 * next event, if the note is tied on to it, to check in turn.
 */
private fun untieIfBroken(at: EventAt, changes: MutableMap<ElementId, Event>): EventAt? {
    val note = at.event as? NoteEvent ?: return null
    val next = at.line.events.getOrNull(at.position + 1)?.second as? NoteEvent
    val pitches = next?.notes?.map { it.pitch }.orEmpty().toSet()
    if (note.notes.any { it.tiedToNext && it.pitch !in pitches }) {
        changes[note.id] =
            note.copy(notes = note.notes.map { if (it.pitch in pitches) it else it.copy(tiedToNext = false) })
    }
    val tiedOn = next != null && note.notes.any { it.tiedToNext && it.pitch in pitches }
    return if (tiedOn) EventAt(at.line, at.position + 1) else null
}

/**
 * This score with the note just before the event [id] on its staff, in the measure before if [id] starts a measure,
 * untied from it if it was tied to a pitch [id] doesn't have, as when something is entered between tied notes.
 */
internal fun Score.withoutBrokenTieInto(id: ElementId): Score {
    val at = staffLines().event(id) ?: return this
    val before = at.line.events.getOrNull(at.position - 1)?.second ?: return this
    return untiedWhereBroken(listOf(before.id))
}
