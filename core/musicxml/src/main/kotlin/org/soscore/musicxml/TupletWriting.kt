package org.soscore.musicxml

import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.Tuplets

/* Writing tuplets, for StaffWriting: each note's `<time-modification>`, and where each group starts and stops. */

/** Where a tuplet group starts and stops, by event index, and whether each is drawn with a bracket. */
internal fun tupletMarks(events: List<Event>, beamGroups: List<List<Int>>): Map<Int, TupletMark> = buildMap {
    for (group in Tuplets.groups(events)) {
        val bracket = Tuplets.bracketed(group, beamGroups)
        put(group.first, TupletMark(start = true, stop = group.first == group.last, bracket))
        if (group.last != group.first) put(group.last, TupletMark(start = false, stop = true, bracket))
    }
}

/** A note that starts or stops a tuplet group, or both if it's the group's only note. */
internal class TupletMark(val start: Boolean, val stop: Boolean, val bracket: Boolean)

/** How a note in a tuplet is fitted to it: its actual notes in the time of its normal ones, and their type. */
internal fun Xml.timeModification(d: Duration) {
    val t = d.tuplet ?: return
    tag("time-modification") {
        text("actual-notes", t.actual)
        text("normal-notes", t.normal)
        if (t.unit != d.value) text("normal-type", StaffWriting.TYPES.getValue(t.unit))
    }
}

/** The `<tuplet>` marks for a note that starts or stops a group, inside its `<notations>`. */
internal fun Xml.tupletNotation(mark: TupletMark) {
    val bracket = if (mark.bracket) "yes" else "no"
    if (mark.start) tag("tuplet", "type" to "start", "number" to "1", "bracket" to bracket)
    if (mark.stop) tag("tuplet", "type" to "stop", "number" to "1")
}
