package org.soscore.editing

import org.soscore.model.Clef
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/** Where an event is: its part, the staff of that part, and its measure. */
internal class EventPlace(val part: Int, val staff: Int, val measure: Int)

/**
 * The events of one staff of one part, in order through the score, with where each one is. Ties and the notes
 * before and after a note are found along these, across barlines.
 */
internal class StaffLine(val events: List<Pair<EventPlace, Event>>) {
    private val positions: Map<ElementId, Int> by lazy {
        HashMap<ElementId, Int>(events.size * 2).apply { events.forEachIndexed { i, e -> putIfAbsent(e.second.id, i) } }
    }

    /** The position of the event [id] in this line, or -1. */
    fun indexOf(id: ElementId): Int = positions[id] ?: -1
}

/**
 * Every staff of every part, as a [StaffLine]. Worked out once per score: a score never changes, and the edits on
 * offer are checked for each symbol in view as screen readers and switch devices ask for them, each check needing
 * these lines, which run through the whole score.
 */
internal fun Score.staffLines(): List<StaffLine> {
    lastLines?.let { (score, lines) -> if (score === this) return lines }
    val lines = parts.flatMapIndexed { p, part ->
        (0 until part.staves).map { s ->
            StaffLine(
                part.measures.flatMapIndexed { m, measure ->
                    measure.staves[s].events.map { EventPlace(p, s, m) to it }
                },
            )
        }
    }
    lastLines = this to lines
    return lines
}

/** The score [staffLines] last worked on, and its lines; read and written whole, so any thread sees a matching pair. */
@Volatile
private var lastLines: Pair<Score, List<StaffLine>>? = null

/** A note within the score: note [index] of event [event], at [position] in [line]. */
internal class NoteAt(val line: StaffLine, val position: Int, val index: Int) {
    val place: EventPlace get() = line.events[position].first
    val event: NoteEvent get() = line.events[position].second as NoteEvent
    val pitch: Pitch get() = event.notes[index].pitch
}

/** Note [index] of the event [eventId], or null if there's no such note. */
internal fun List<StaffLine>.note(eventId: ElementId, index: Int): NoteAt? {
    for (line in this) {
        val position = line.indexOf(eventId)
        if (position < 0) continue
        val event = line.events[position].second as? NoteEvent ?: return null
        return if (index in event.notes.indices) NoteAt(line, position, index) else null
    }
    return null
}

/**
 * The notes tied together with [note], first to last, including [note]: one sounding note, which moves as one.
 * A tie joins a note to the note of the same pitch in the next event on its staff.
 */
internal fun tieChain(note: NoteAt): List<NoteAt> {
    val before = generateSequence(note, ::tiedFrom).drop(1).toList().asReversed()
    val after = generateSequence(note, ::tiedTo).drop(1).toList()
    return before + note + after
}

/** The note tied to [note] from the event before, or null. */
private fun tiedFrom(note: NoteAt): NoteAt? {
    val before = note.line.events.getOrNull(note.position - 1)?.second as? NoteEvent ?: return null
    val i = before.notes.indexOfFirst { it.pitch == note.pitch && it.tiedToNext }
    return if (i >= 0) NoteAt(note.line, note.position - 1, i) else null
}

/** The note [note] is tied to in the event after, or null. */
private fun tiedTo(note: NoteAt): NoteAt? {
    if (!note.event.notes[note.index].tiedToNext) return null
    val next = note.line.events.getOrNull(note.position + 1)?.second as? NoteEvent ?: return null
    val i = next.notes.indexOfFirst { it.pitch == note.pitch }
    return if (i >= 0) NoteAt(note.line, note.position + 1, i) else null
}

/** The event at [position] in [line], with where it is. */
internal class EventAt(val line: StaffLine, val position: Int) {
    val place: EventPlace get() = line.events[position].first
    val event: Event get() = line.events[position].second
}

/** The event [id], or null if there's none. */
internal fun List<StaffLine>.event(id: ElementId): EventAt? {
    for (line in this) {
        val position = line.indexOf(id)
        if (position >= 0) return EventAt(line, position)
    }
    return null
}

/**
 * This score with each event whose ID is in [changes] replaced. Only the measures and parts holding a changed
 * event are copied, so the rest stay the same objects, and the layout reuses its work for them.
 */
internal fun Score.replacingEvents(changes: Map<ElementId, Event>): Score {
    if (changes.isEmpty()) return this
    val newParts = parts.map { part ->
        var partChanged = false
        val measures = part.measures.map { measure ->
            val touched = measure.staves.any { staff -> staff.events.any { it.id in changes } }
            if (!touched) {
                measure
            } else {
                partChanged = true
                measure.copy(
                    staves = measure.staves.map { staff ->
                        staff.copy(events = staff.events.map { changes[it.id] ?: it })
                    },
                )
            }
        }
        if (partChanged) part.copy(measures = measures) else part
    }
    return copy(parts = newParts)
}
