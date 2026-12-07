package org.soscore.musicxml

import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.Tuplets

/*
 * Writing tuplets and other notations, for StaffWriting: each note's `<time-modification>`, where each tuplet
 * group starts and stops, and a note's `<notations>`.
 */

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

/**
 * The marks written on one note, in its `<notations>`: its [articulations] and fermata, its [arpeggio], and the
 * [glides] starting and stopping on it.
 */
internal class NoteMarks(
    val articulations: Set<Articulation> = emptySet(),
    val arpeggio: Arpeggio? = null,
    val glides: List<GlideMark> = emptyList(),
) {
    val isEmpty: Boolean get() = articulations.isEmpty() && arpeggio == null && glides.isEmpty()
}

/** A glissando or slide starting or stopping on a note: its [kind], whether it [start]s, and its [number]. */
internal class GlideMark(val kind: Glide, val start: Boolean, val number: Int)

/**
 * A note's `<notations>`, if it has any: the ties into and out of it, its slurs' stops and starts, its tuplet, and
 * its [marks].
 */
internal fun Xml.notations(
    tieStop: Boolean,
    tieStart: Boolean,
    slurs: List<Pair<String, Int>>,
    tuplet: TupletMark?,
    marks: NoteMarks,
) {
    if (listOf(tieStop, tieStart, slurs.isNotEmpty(), tuplet != null, !marks.isEmpty).none { it }) return
    tag("notations") {
        if (tieStop) tag("tied", "type" to "stop")
        if (tieStart) tag("tied", "type" to "start")
        for ((type, number) in slurs) tag("slur", "type" to type, "number" to "$number")
        tuplet?.let { tupletNotation(it) }
        // Those stopping first, as a note may end one glide and start the next.
        for (glide in marks.glides.sortedBy { it.start }) {
            val name = GlideReading.KINDS.entries.first { it.value == glide.kind }.key
            val type = if (glide.start) "start" else "stop"
            tag(name, "type" to type, "number" to "${glide.number}", "line-type" to GlideReading.USUAL[glide.kind])
        }
        articulations(marks.articulations)
        marks.arpeggio?.let { arpeggiate(it) }
    }
}

/** [arpeggio] as an `<arpeggiate>`, with its direction if it has an arrow. */
private fun Xml.arpeggiate(arpeggio: Arpeggio) = when (arpeggio) {
    Arpeggio.PLAIN -> tag("arpeggiate")
    Arpeggio.UP -> tag("arpeggiate", "direction" to "up")
    Arpeggio.DOWN -> tag("arpeggiate", "direction" to "down")
}

/** [marks] as `<articulations>` and a `<fermata>`, inside a note's `<notations>`. */
private fun Xml.articulations(marks: Set<Articulation>) {
    val names = Articulation.entries.filter { it in marks }.mapNotNull(ArticulationReading::name)
    if (names.isNotEmpty()) tag("articulations") { names.forEach { tag(it) } }
    if (Articulation.FERMATA in marks) tag("fermata", "type" to "upright")
}
