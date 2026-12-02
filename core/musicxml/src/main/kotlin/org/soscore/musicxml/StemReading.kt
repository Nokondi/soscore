package org.soscore.musicxml

import org.soscore.model.Beaming
import org.soscore.model.Clef
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.StemDirection
import org.soscore.model.Stems
import org.soscore.model.TimeSignature

/**
 * Stems as a file gives them. Most programs write a stem on every note; soscore keeps one only where it points
 * another way than [Stems] would draw it, and leaves the rest to the rule, so moving a note still turns its stem.
 */
internal object StemReading {
    /** The direction a `<stem>` element's text gives, or null for none, "none" or "double". */
    fun direction(text: String?): StemDirection? = when (text?.trim()) {
        "up" -> StemDirection.UP
        "down" -> StemDirection.DOWN
        else -> null
    }

    /**
     * [part] with each stem that points the way the rule would draw it left to the rule. A beamed group is drawn
     * one way, the first set in it, so it's settled as a whole: left to the rule if that's the rule's way, or every
     * note of it set that way. Reading what soscore wrote then gives the same score again.
     */
    fun kept(part: Part): Part {
        val clefs = MutableList(part.staves) { Clef.TREBLE }
        var time = TimeSignature.FOUR_FOUR
        val measures = part.measures.map { measure ->
            measure.time?.let { time = it }
            val staves = measure.staves.mapIndexed { s, staff ->
                staff.clef?.let { clefs[s] = it }
                if (staff.events.none { (it as? NoteEvent)?.stem != null }) {
                    staff
                } else {
                    staff.copy(events = settled(staff.events, clefs[s], time, measure.pickup))
                }
            }
            measure.copy(staves = staves)
        }
        return part.copy(measures = measures)
    }

    /** [events], one staff's measure, with their stems settled as [kept] says. */
    private fun settled(events: List<Event>, clef: Clef, time: TimeSignature, pickup: Boolean): List<Event> {
        val unset = events.map { if (it is NoteEvent) it.copy(stem = null) else it }
        val byRule = Stems.drawnUp(unset, clef, time, pickup)
        // Each event's stem, as the group it's in, or it alone, settles it.
        val stems = arrayOfNulls<StemDirection>(events.size)
        val grouped = mutableSetOf<Int>()
        val groups = Beaming.groups(unset, time, pickup) + events.indices.map { listOf(it) }
        for (group in groups) {
            if (!grouped.addAll(group)) continue
            val way = group.firstNotNullOfOrNull { (events[it] as? NoteEvent)?.stem }
            val kept = way?.takeIf { (it == StemDirection.UP) != byRule[group.first()] }
            group.forEach { stems[it] = kept }
        }
        return events.mapIndexed { i, event -> if (event is NoteEvent) event.copy(stem = stems[i]) else event }
    }
}
