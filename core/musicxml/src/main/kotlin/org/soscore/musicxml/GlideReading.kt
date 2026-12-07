package org.soscore.musicxml

import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.NoteEvent
import org.soscore.model.Part

/**
 * Pairs one part's `<glissando>` and `<slide>` starts and stops, by staff, kind and number, as its notes are read, and
 * puts each glide on the note it starts from once the part is read. One that doesn't go on to the next note or chord
 * on its staff (or starts or stops on a rest, or misses a start or stop) is left out, with a warning; one drawn with
 * another kind of line than its usual is kept, with a warning that it's drawn with the usual one.
 */
internal class GlideReading(private val part: PartReader) {
    /** The event each open glide started on, by staff, kind and number. */
    private val open = HashMap<Triple<Int, Glide, String>, ElementId>()

    /** Each glide's end and kind, by the event it starts on. */
    private val ends = LinkedHashMap<ElementId, Pair<ElementId, Glide>>()

    /** The glide marks of note [n], whose event is [eventId] on staff [staff]; [rest] if it's a rest. */
    fun read(n: XmlNode, eventId: ElementId, staff: Int, rest: Boolean) {
        for (mark in n.children("notations").flatMap { it.children }) {
            val kind = KINDS[mark.name] ?: continue
            if ((mark.attr("line-type") ?: USUAL.getValue(kind)) != USUAL.getValue(kind)) part.warn(LINE)
            val key = Triple(staff, kind, mark.attr("number") ?: "1")
            when (mark.attr("type")) {
                "start" -> if (rest) part.warn(LEFT_OUT) else open[key] = eventId
                "stop" -> stop(key, eventId, rest)
            }
        }
    }

    private fun stop(key: Triple<Int, Glide, String>, eventId: ElementId, rest: Boolean) {
        val from = open.remove(key)
        if (from == null || rest || from == eventId) part.warn(LEFT_OUT) else ends[from] = eventId to key.second
    }

    /** [p] with each glide on the note it starts from, if it goes on to the next note on its staff. */
    fun applied(p: Part): Part {
        if (open.isNotEmpty()) part.warn(LEFT_OUT)
        if (ends.isEmpty()) return p
        val kept = HashMap<ElementId, Glide>()
        for (staff in 0 until p.staves) {
            p.measures.flatMap { it.staves[staff].events }.zipWithNext().forEach { (a, b) ->
                val (to, kind) = ends[a.id] ?: return@forEach
                if (to == b.id && a is NoteEvent && b is NoteEvent) kept[a.id] = kind
            }
        }
        if (kept.size < ends.size) part.warn(LEFT_OUT)
        return p.withEvents { e -> kept[e.id]?.let { (e as NoteEvent).copy(glide = it) } ?: e }
    }

    /** This part with each event [change]d, copying only the measures it changes. */
    private fun Part.withEvents(change: (Event) -> Event): Part = copy(
        measures = measures.map { m ->
            val staves = m.staves.map { s -> s.copy(events = s.events.map(change)) }
            if (staves == m.staves) m else m.copy(staves = staves)
        },
    )

    companion object {
        /** MusicXML's names for the glides, and each one's usual line. */
        val KINDS = mapOf("glissando" to Glide.GLISSANDO, "slide" to Glide.SLIDE)
        val USUAL = mapOf(Glide.GLISSANDO to "wavy", Glide.SLIDE to "solid")

        private const val LEFT_OUT = "Glissandos and slides that don't go on to the next note were left out"
        private const val LINE = "Glissandos and slides with another kind of line, such as dashed, were drawn with " +
            "their usual line"
    }
}
