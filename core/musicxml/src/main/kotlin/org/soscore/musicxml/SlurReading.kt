package org.soscore.musicxml

import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Slurs

/**
 * Pairs one part's `<slur>` starts and stops, by staff and number, as its notes are read, and puts each slur on the
 * note it starts from once the part is read. Slurs SOScore can't show (between staves, starting or ending on a rest,
 * crossing another, or with a start or stop missing) are left out, with a warning.
 */
internal class SlurReading(private val part: PartReader) {
    /** The event each open slur started on, by staff and number. */
    private val open = HashMap<Pair<Int, String>, ElementId>()

    /** Each slur's end, by the event it starts on. */
    private val ends = LinkedHashMap<ElementId, ElementId>()

    /** The `<slur>` marks of note [n], whose event is [eventId] on staff [staff]; [rest] if it's a rest. */
    fun read(n: XmlNode, eventId: ElementId, staff: Int, rest: Boolean) {
        for (slur in n.children("notations").flatMap { it.children("slur") }) {
            val number = slur.attr("number") ?: "1"
            when (slur.attr("type")) {
                "start" -> if (rest) part.warn(LEFT_OUT) else open[staff to number] = eventId
                "stop" -> stop(staff, number, eventId, rest)
            }
        }
    }

    private fun stop(staff: Int, number: String, eventId: ElementId, rest: Boolean) {
        val from = open.remove(staff to number)
        when {
            from != null && !rest && from != eventId -> ends[from] = eventId

            // A stop with its start on another staff, or on a rest, or with no start kept (in a voice left out).
            from != null || open.keys.any { it.second == number } -> part.warn(LEFT_OUT)
        }
    }

    /** [p] with each slur on the note it starts from, and a warning for any that aren't shown after all. */
    fun applied(p: Part): Part {
        if (open.isNotEmpty()) part.warn(LEFT_OUT)
        val result = p.withEvents { e ->
            val to = ends[e.id]
            if (to != null && e is NoteEvent) e.copy(slurTo = to) else e
        }
        val shown = (0 until result.staves).flatMap { Slurs.of(result, it) }.map { it.from }.toSet()
        if (shown.size < ends.size) part.warn(LEFT_OUT)
        // Those not shown, such as one crossing another, aren't kept either.
        return if (shown.size == ends.size) {
            result
        } else {
            result.withEvents { e ->
                if (e is NoteEvent && e.slurTo != null &&
                    e.id !in shown
                ) {
                    e.copy(slurTo = null)
                } else {
                    e
                }
            }
        }
    }

    /** This part with each event [change]d, copying only the measures it changes. */
    private fun Part.withEvents(change: (Event) -> Event): Part = copy(
        measures = measures.map { m ->
            val staves = m.staves.map { s -> s.copy(events = s.events.map(change)) }
            if (staves == m.staves) m else m.copy(staves = staves)
        },
    )

    private companion object {
        const val LEFT_OUT = "Slurs between staves, on rests, crossing another slur, or without an end were left out"
    }
}
