package org.soscore.editing

import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glides
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.Slurs

/**
 * This score without the slurs that aren't there any more (see [Slurs]): their ends turned into rests, deleted, or
 * swapped before their starts. Only the measures holding one are copied; with none, it's this score.
 */
internal fun Score.withoutBrokenSlurs(): Score {
    val changes = mutableMapOf<ElementId, Event>()
    for (part in parts) {
        for (staff in 0 until part.staves) {
            val events = part.measures.flatMap { it.staves[staff].events }
            val starts = events.filter { (it as? NoteEvent)?.slurTo != null }
            if (starts.isEmpty()) continue
            val kept = Slurs.of(events).map { it.from }.toSet()
            for (e in starts) if (e.id !in kept) changes[e.id] = (e as NoteEvent).copy(slurTo = null)
        }
    }
    return replacingEvents(changes)
}

/**
 * This score without the glides that go nowhere (see [Glides]): from a note whose next event on its staff is now a
 * rest, or that ends the staff. Only the measures holding one are copied; with none, it's this score.
 */
internal fun Score.withoutBrokenGlides(): Score {
    val changes = mutableMapOf<ElementId, Event>()
    for (part in parts) {
        for (staff in 0 until part.staves) {
            val events = part.measures.flatMap { it.staves[staff].events }
            val starts = events.filter { (it as? NoteEvent)?.glide != null }
            if (starts.isEmpty()) continue
            val kept = Glides.of(events).map { it.from.id }.toSet()
            for (e in starts) if (e.id !in kept) changes[e.id] = (e as NoteEvent).copy(glide = null)
        }
    }
    return replacingEvents(changes)
}
