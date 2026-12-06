package org.soscore.playback

import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Slurs
import org.soscore.model.TimeSignature

/**
 * Makes a [Timeline] of a score: what it sounds like, played.
 *
 * - **Order:** the measures in turn, each end repeat going back once to the last start repeat, or, if there's none
 *   since the last repeat ended, to just after it (or the start). The first part's measures say where repeats are.
 * - **Lengths:** a measure lasts its time signature, or longer if a staff holds more; a pickup, what it holds. Every
 *   part's measure starts together, as they're drawn.
 * - **Notes:** each note of each event, in time on its staff; a full-measure rest is silent for the whole measure.
 *   A note tied to the next note of the same pitch sounds as one note with it; a tie to nothing is let go.
 * - **Articulations:** under a slur or tenuto, a note sounds its whole length; staccato, half; staccatissimo, a
 *   quarter ([Touch]). An accent plays it [ACCENT] louder, and marcato [MARCATO] louder.
 * - **Dynamics:** how hard a part's notes are played, from its latest dynamic mark ([Dynamics]); mf before any.
 * - **Tempo:** from tempo marks in any part ([Tempos]); quarter = 120 until the first. While a note or rest with a
 *   fermata sounds, in any part, the music goes half as fast, so it's held twice its length.
 */
object Timelines {
    fun of(score: Score): Timeline {
        val structure = score.parts.firstOrNull()?.measures.orEmpty()
        val lengths = lengths(score)
        val played = mutableListOf<PlayedMeasure>()
        var at = 0
        for (index in order(score)) {
            played += PlayedMeasure(index, at, lengths[index])
            at += lengths[index]
        }
        if (structure.isEmpty()) return Timeline(emptyList(), listOf(TempoChange(0, Tempos.DEFAULT)), emptyList())
        val fermatas = mutableListOf<IntRange>()
        val notes = score.parts.flatMapIndexed { p, part ->
            notes(p, part, played, Dynamics.of(part, played), fermatas)
        }
        return Timeline(
            notes.sortedWith(compareBy({ it.start }, { it.part }, { it.pitch })),
            Tempos.held(Tempos.of(score, played), fermatas),
            played,
        )
    }

    /** How much louder an accent plays a note, and marcato, in MIDI velocity. */
    const val ACCENT = 20
    const val MARCATO = 32

    /**
     * The measures of [timeline] (made from [score]) that playing measures [first] to [last] alone plays: from
     * [first], repeats within them taken, but not one going back to before [first], and nothing after [last]. They're
     * found where they're played in the whole score, so the tempo, dynamics and ties leading into them hold. Measures
     * 1 to 2 of `|: 1 2 :| 3` play 1 2 1 2; measures 2 to 3, 2 3 (the second time 2 is played); 1 to 2 of
     * `|: 1 2 3 :|`, 1 2. Empty if [first] is never played.
     */
    fun range(score: Score, timeline: Timeline, first: Int, last: Int): List<PlayedMeasure> {
        val order = order(score, first..maxOf(first, last))
        val played = timeline.measures
        val at = played.indices.firstOrNull { s ->
            order.indices.all { k -> played.getOrNull(s + k)?.index == order[k] }
        }
        // Found unless the score's repeats are stranger than a range can follow: then from where [first] is first
        // played, while the measures stay within the range.
        if (at != null) return played.subList(at, at + order.size)
        val start = played.indexOfFirst { it.index == first }
        if (start < 0) return emptyList()
        return played.drop(start).takeWhile { it.index in first..last }
    }

    /**
     * The order measures are played in, by index: repeats taken once. Within [range] alone, if given: a repeat that
     * would go back to before it isn't taken.
     */
    internal fun order(score: Score, range: IntRange? = null): List<Int> {
        val measures = score.parts.firstOrNull()?.measures.orEmpty()
        val from = range?.first ?: 0
        val to = minOf(range?.last ?: Int.MAX_VALUE, measures.size - 1)
        val order = mutableListOf<Int>()
        val repeated = mutableSetOf<Int>()
        // Where an end repeat goes back to, as it would be on reaching [from].
        var back = 0
        for (j in 0 until from) {
            if (measures.getOrNull(j)?.startRepeat == true) back = j
            if (measures.getOrNull(j)?.endBarline == Barline.REPEAT_END) back = j + 1
        }
        var i = from
        while (i <= to) {
            if (measures[i].startRepeat) back = i
            order += i
            if (measures[i].endBarline == Barline.REPEAT_END) {
                if (back >= from && repeated.add(i)) {
                    i = back
                    continue
                }
                // Repeated, or going back out of the range: a later end repeat with no start repeat goes back to here.
                back = i + 1
            }
            i++
        }
        return order
    }

    /** Each measure's length, by index: its time signature's, or more if a staff of any part holds more. */
    private fun lengths(score: Score): List<Int> {
        val count = score.parts.maxOfOrNull { it.measures.size } ?: 0
        var time = TimeSignature.FOUR_FOUR
        return (0 until count).map { i ->
            score.parts.firstOrNull()?.measures?.getOrNull(i)?.time?.let { time = it }
            val held = score.parts.maxOf { part ->
                part.measures.getOrNull(i)?.staves?.maxOf { staff ->
                    staff.events.sumOf { if (it is RestEvent && it.fullMeasure) 0 else it.duration.ticks }
                } ?: 0
            }
            val pickup = score.parts.firstOrNull()?.measures?.getOrNull(i)?.pickup == true
            if (pickup && held > 0) held else maxOf(time.measureTicks, held)
        }
    }

    /**
     * Part [p]'s notes, as [played], ties joined, each as hard as [dynamics] says at its start. Adds when each of its
     * notes and rests with a fermata sounds to [fermatas].
     */
    private fun notes(
        p: Int,
        part: Part,
        played: List<PlayedMeasure>,
        dynamics: Dynamics,
        fermatas: MutableList<IntRange>,
    ): List<TimedNote> {
        val out = mutableListOf<TimedNote>()
        for (staff in 0 until part.staves) {
            val line = StaffNotes(p, staff, dynamics, out, slurred(part, staff))
            for (measure in played) {
                var at = measure.start
                for (event in part.measures.getOrNull(measure.index)?.staves?.getOrNull(staff)?.events.orEmpty()) {
                    val length = line.play(event, at)
                    // A full-measure rest takes no time of its own: it fills the measure.
                    val held = if (length == 0) measure.length else length
                    if (Articulation.FERMATA in event.articulations && held > 0) fermatas += at until at + held
                    at += length
                }
            }
        }
        return out
    }

    /** The notes and chords under a slur on staff [staff] of [part]: from each slur's first up to its last. */
    private fun slurred(part: Part, staff: Int): Set<ElementId> {
        val events = part.measures.flatMap { it.staves[staff].events }
        val slurs = Slurs.of(events)
        if (slurs.isEmpty()) return emptySet()
        val index = events.withIndex().associate { (i, e) -> e.id to i }
        return slurs.flatMapTo(HashSet()) { s ->
            events.subList(index.getValue(s.from), index.getValue(s.to)).map { it.id }
        }
    }
}

/**
 * The notes of staff [staff] of part [part], played event by event into [out], ties joined; those in [slurred]
 * legato, unless staccato.
 */
private class StaffNotes(
    private val part: Int,
    private val staff: Int,
    private val dynamics: Dynamics,
    private val out: MutableList<TimedNote>,
    private val slurred: Set<ElementId>,
) {
    /** Notes tied on into what comes next: by pitch, their place in [out]. */
    private val tied = mutableMapOf<Int, Int>()

    /**
     * Plays [event] at [at]; returns how long it lasts, in ticks: none for a full-measure rest, which fills its
     * measure.
     */
    fun play(event: Event, at: Int): Int {
        if (event is RestEvent && event.fullMeasure) {
            tied.clear()
            return 0
        }
        val length = event.duration.ticks
        val sounding = (event as? NoteEvent)?.notes.orEmpty()
        val touch = touchOf(event)
        val velocity = (dynamics.at(at) + loudnessOf(event)).coerceAtMost(MAX_VELOCITY)
        // A tie to a pitch that doesn't come next is let go.
        tied.keys.retainAll(sounding.map { it.pitch.midi }.toSet())
        for (note in sounding) {
            val pitch = note.pitch.midi
            val held = tied[pitch]?.takeIf { out[it].start + out[it].length == at }
            val index = if (held != null) {
                out[held] = out[held].copy(length = out[held].length + length, touch = touch)
                held
            } else {
                out += TimedNote(part, staff, pitch, at, length, velocity, touch)
                out.lastIndex
            }
            if (note.tiedToNext) tied[pitch] = index else tied.remove(pitch)
        }
        return length
    }

    /** How much of its length [event] sounds: as its articulations say, or whole under a slur. */
    private fun touchOf(event: Event): Touch {
        val marks = event.articulations
        return when {
            Articulation.STACCATISSIMO in marks -> Touch.STACCATISSIMO
            Articulation.STACCATO in marks -> Touch.STACCATO
            Articulation.TENUTO in marks || event.id in slurred -> Touch.HELD
            else -> Touch.NORMAL
        }
    }

    /** How much louder [event] is played for an accent or marcato. */
    private fun loudnessOf(event: Event): Int = when {
        Articulation.MARCATO in event.articulations -> Timelines.MARCATO
        Articulation.ACCENT in event.articulations -> Timelines.ACCENT
        else -> 0
    }

    private companion object {
        const val MAX_VELOCITY = 127
    }
}

/** How hard a part's notes are played: from its dynamic marks, in the order they're played. */
internal class Dynamics(private val marks: List<Pair<Int, Int>>) {
    /** The velocity at [tick]: the latest mark's, or mf's before any. */
    fun at(tick: Int): Int = marks.lastOrNull { it.first <= tick }?.second ?: MF

    companion object {
        /** MIDI velocities for pp, p, mp, mf, f and ff. */
        val VELOCITIES = listOf(33, 49, 64, 80, 96, 112)
        private val MF = VELOCITIES[3]

        /**
         * [part]'s dynamic marks, by when they're reached in [played]; and, where a repeat goes back, the dynamic in
         * force there in the score, so the second time through starts as the first did (p before a repeat and f
         * near its end: the repeat starts again at p). A mark where the repeat starts is played again itself.
         */
        fun of(part: Part, played: List<PlayedMeasure>): Dynamics {
            // (when, priority, velocity): at one moment a mark comes after, and so wins over, a dynamic restored.
            val events = mutableListOf<Triple<Int, Int, Int>>()
            for ((i, measure) in played.withIndex()) {
                if (i > 0 && measure.index <= played[i - 1].index) {
                    events += Triple(measure.start, 0, before(part, measure.index))
                }
                for ((offset, velocity) in marksIn(part, measure.index)) {
                    events += Triple(measure.start + offset, 1, velocity)
                }
            }
            return Dynamics(events.sortedWith(compareBy({ it.first }, { it.second })).map { it.first to it.third })
        }

        /** The velocities of measure [index]'s dynamic marks in [part], each with its offset into the measure. */
        private fun marksIn(part: Part, index: Int): List<Pair<Int, Int>> =
            part.measures.getOrNull(index)?.directions.orEmpty().mapNotNull { d ->
                (d.content as? DirectionContent.Dynamic)?.let { d.offset to VELOCITIES[it.mark.ordinal] }
            }.sortedBy { it.first }

        /** The velocity in force at the start of measure [index] of [part], reading the score in order. */
        private fun before(part: Part, index: Int): Int =
            (index - 1 downTo 0).firstNotNullOfOrNull { marksIn(part, it).lastOrNull()?.second } ?: MF
    }
}
