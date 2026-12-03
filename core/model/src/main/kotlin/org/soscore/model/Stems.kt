package org.soscore.model

/**
 * Which way stems point, in one place, so that what's drawn, what's saved to MusicXML and what's read from it agree.
 * A note's stem points the way it's set ([NoteEvent.stem]), or, left to the rule, down when its notes sit mostly on
 * or above the staff's middle line and up when below. A beamed group shares one direction: the first set in it, or
 * the rule's for all its notes.
 */
object Stems {
    /** The staff position of a staff's middle line: 0 is the bottom line, 8 the top. */
    private const val MIDDLE_LINE = 4

    /** Whether a stem with notes at staff positions [staffSteps] points up, by the rule. */
    fun upByRule(staffSteps: List<Int>): Boolean = staffSteps.min() + staffSteps.max() < 2 * MIDDLE_LINE

    /** Whether [event] has a stem: a note or chord shorter than a whole note. */
    fun hasStem(event: Event): Boolean = event is NoteEvent && event.duration.value != NoteValue.WHOLE

    /**
     * Whether each of [events], one staff's measure in [clef] and [time], has its stem drawn up (true) or down
     * (false), by index: null for a rest. A whole note, which has no stem, gets the way one would point. [pickup]
     * says whether the measure is a pickup, whose beats are counted from where a full measure would start.
     */
    fun drawnUp(events: List<Event>, clef: Clef, time: TimeSignature, pickup: Boolean): List<Boolean?> {
        val up = arrayOfNulls<Boolean>(events.size)
        for (group in Beaming.groups(events, time, pickup)) {
            val notes = group.map { events[it] as NoteEvent }
            val set = notes.firstNotNullOfOrNull { it.stem }
            val way = set?.let { it == StemDirection.UP }
                ?: upByRule(notes.flatMap { n -> n.notes.map { clef.staffStep(it.pitch) } })
            group.forEach { up[it] = way }
        }
        events.forEachIndexed { i, event ->
            if (up[i] == null && event is NoteEvent) {
                up[i] =
                    event.stem?.let { it == StemDirection.UP } ?: upByRule(event.notes.map { clef.staffStep(it.pitch) })
            }
        }
        return up.toList()
    }
}
