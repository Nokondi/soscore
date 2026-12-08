package org.soscore.playback

import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.GlideSpan
import org.soscore.model.Glides
import org.soscore.model.Grace
import org.soscore.model.MeasureTimes
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Slurs

/**
 * Makes a [Timeline] of a score: what it sounds like, played.
 *
 * - **Order:** the measures in turn, each end repeat going back once to the last start repeat, or, if there's none
 *   since the last repeat ended, to just after it (or the start); each time through plays only its endings
 *   ([PlayOrder]). The first part's measures say where repeats and endings are.
 * - **Lengths:** a measure lasts its time signature, or longer if a staff holds more; a pickup, what it holds. Every
 *   part's measure starts together, as they're drawn.
 * - **Notes:** each note of each event, in time on its staff; a full-measure rest is silent for the whole measure.
 *   A note tied to the next note of the same pitch sounds as one note with it; a tie to nothing is let go.
 * - **Arpeggios:** a rolled chord's notes start one after another, [ARPEGGIO_STEP] apart, and end together.
 * - **Grace notes:** in their note's time, on its beat: an acciaccatura a thirty-second note, an appoggiatura half
 *   the note's length; the note sounds the rest.
 * - **Pedal:** each note that starts while the sustain pedal is down sounds on until it comes up.
 * - **Glissandos and slides:** a note sounds its first half, then the notes between it and the next are played in
 *   turn: the key's scale for a glissando, every semitone for a slide.
 * - **Articulations:** under a slur or tenuto, a note sounds its whole length; staccato, half; staccatissimo, a
 *   quarter ([Touch]). An accent plays it [ACCENT] louder, and marcato [MARCATO] louder.
 * - **Dynamics:** how hard a part's notes are played, from its latest dynamic mark ([Dynamics]); mf before any.
 * - **Tempo:** from tempo marks in any part ([Tempos]); quarter = 120 until the first. While a note or rest with a
 *   fermata sounds, in any part, the music goes half as fast, so it's held twice its length.
 */
object Timelines {
    fun of(score: Score): Timeline {
        val structure = score.parts.firstOrNull()?.measures.orEmpty()
        val lengths = MeasureTimes.lengths(score)
        val played = mutableListOf<PlayedMeasure>()
        var at = 0
        for (index in order(score)) {
            played += PlayedMeasure(index, at, lengths[index])
            at += lengths[index]
        }
        if (structure.isEmpty()) return Timeline(emptyList(), listOf(TempoChange(0, Tempos.DEFAULT)), emptyList())
        val fermatas = mutableListOf<IntRange>()
        val written = writtenStarts(lengths)
        val notes = score.parts.flatMapIndexed { p, part ->
            sustained(
                notes(p, part, played, Dynamics.of(part, played, lengths), fermatas),
                pedals(part, played, written),
            )
        }
        return Timeline(
            notes.sortedWith(compareBy({ it.start }, { it.part }, { it.pitch })),
            Tempos.held(Tempos.of(score, played), fermatas),
            played,
        )
    }

    /** Semitones in a fifth and an octave, and the major scale's notes, in semitones above its keynote. */
    internal const val FIFTH = 7
    internal const val OCTAVE = 12
    internal val MAJOR_SCALE = setOf(0, 2, 4, 5, 7, 9, 11)

    /** How long an acciaccatura is played: a thirty-second note. */
    const val ACCIACCATURA = Timeline.TICKS_PER_QUARTER / 8

    /** How far apart an arpeggio's notes start: a sixty-fourth note. */
    const val ARPEGGIO_STEP = Timeline.TICKS_PER_QUARTER / 16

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

    /** The order measures are played in, by index, repeats and endings taken: see [PlayOrder]. */
    internal fun order(score: Score, range: IntRange? = null): List<Int> =
        PlayOrder(score.parts.firstOrNull()?.measures.orEmpty(), range).order()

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
        // The key in force in each measure, for the notes a glissando passes.
        var fifths = 0
        val keys = part.measures.map { m -> m.key?.fifths?.also { fifths = it } ?: fifths }
        for (staff in 0 until part.staves) {
            val glides = Glides.of(part, staff).associateBy { it.from.id }
            val line = StaffNotes(p, staff, dynamics, out, slurred(part, staff), glides)
            for (measure in played) {
                var at = measure.start
                for (event in part.measures.getOrNull(measure.index)?.staves?.getOrNull(staff)?.events.orEmpty()) {
                    val length = line.play(event, at, keys.getOrElse(measure.index) { 0 })
                    // A full-measure rest takes no time of its own: it fills the measure.
                    val held = if (length == 0) measure.length else length
                    if (Articulation.FERMATA in event.articulations && held > 0) fermatas += at until at + held
                    at += length
                }
            }
        }
        return out
    }

    /**
     * When [part]'s pedals are down as [played], measures starting at [written] ticks in the score as written: each
     * from when it's reached to its end as played ([playedEnd]).
     */
    private fun pedals(part: Part, played: List<PlayedMeasure>, written: List<Int>): List<IntRange> =
        played.withIndex().flatMap { (i, m) ->
            part.measures.getOrNull(m.index)?.directions.orEmpty().mapNotNull { d ->
                (d.content as? DirectionContent.Pedal)?.let {
                    (m.start + d.offset) until playedEnd(played, i, d.offset, it.length, written)
                }
            }
        }

    /**
     * [notes] with each one that starts while a pedal is down sounding on until it comes up, or until the same note
     * starts again, if that's sooner. One that would stop sounding later anyway, as its touch has it
     * ([MidiFiles.sounding]: a staccato note half its length, say), is left as it is.
     */
    private fun sustained(notes: List<TimedNote>, pedals: List<IntRange>): List<TimedNote> {
        if (pedals.isEmpty()) return notes
        val starts = notes.groupBy { it.pitch }.mapValues { (_, same) -> same.map { it.start }.sorted() }
        return notes.map { note ->
            val pedal = pedals.firstOrNull { note.start in it } ?: return@map note
            val again = starts.getValue(note.pitch).firstOrNull { it > note.start } ?: Int.MAX_VALUE
            val end = minOf(pedal.last + 1, again)
            if (end > note.start + MidiFiles.sounding(note)) {
                note.copy(length = end - note.start, touch = Touch.HELD)
            } else {
                note
            }
        }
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
    /** The glides, by the note or chord each starts from. */
    private val glides: Map<ElementId, GlideSpan> = emptyMap(),
) {
    /** Notes tied on into what comes next: by pitch, their place in [out]. */
    private val tied = mutableMapOf<Int, Int>()

    /**
     * Plays [event] at [at], in the key of [fifths] sharps (flats, if negative); returns how long it lasts, in ticks:
     * none for a full-measure rest, which fills its measure.
     */
    fun play(event: Event, at: Int, fifths: Int = 0): Int {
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
        // Grace notes first, in the note's time: it starts once they're played, and is rolled in what's left.
        val graces = (event as? NoteEvent)?.graces.orEmpty()
        val graced = graceTime(graces, length)
        val rolled = (event as? NoteEvent)?.let { rolled(it, length - graced) }.orEmpty()
        graces.forEachIndexed { i, g ->
            val each = graced / graces.size
            g.pitches.forEach { out += TimedNote(part, staff, it.midi, at + i * each, each, velocity, Touch.NORMAL) }
        }
        // Each note's place in [out]: a new note's, or, tied on, the note it holds on.
        val indices = sounding.map { note ->
            val pitch = note.pitch.midi
            val held = tied[pitch]?.takeIf { out[it].start + out[it].length == at }
            val index = if (held != null) {
                out[held] = out[held].copy(length = out[held].length + length, touch = touch)
                held
            } else {
                val late = graced + (rolled[pitch] ?: 0)
                out += TimedNote(part, staff, pitch, at + late, length - late, velocity, touch)
                out.lastIndex
            }
            if (note.tiedToNext) tied[pitch] = index else tied.remove(pitch)
            index
        }
        glides[event.id]?.let { glide(it, indices, at, length, fifths) }
        return length
    }

    /**
     * Plays [span], from a note or chord at [at], [length] long, whose notes sound as [indices] in [out]: each of its
     * notes, unless tied on, sounds until halfway through it (a note tied into it, from where it was struck), then
     * the notes between it and the next are played in turn over its second half, as loud as it: the scale of the key
     * of [fifths] for a glissando, every semitone for a slide.
     */
    private fun glide(span: GlideSpan, indices: List<Int>, at: Int, length: Int, fifths: Int) {
        val half = at + length / 2
        val gliding = span.pairs.filterNot { (a, _) -> span.from.notes[a].tiedToNext }
        for ((a, b) in gliding) {
            val sounding = indices.getOrNull(a) ?: continue
            val note = out[sounding]
            val passed = between(note.pitch, span.to.notes[b].pitch.midi, span.kind, fifths)
            if (passed.isNotEmpty()) {
                out[sounding] = note.copy(length = maxOf(1, half - note.start))
                val step = (at + length - half) / passed.size
                passed.forEachIndexed { i, p ->
                    out += TimedNote(part, staff, p, half + i * step, step, note.velocity, Touch.HELD)
                }
            }
        }
    }

    /** The pitches strictly between [from] and [to], in order: in the major scale of [fifths] for a glissando. */
    private fun between(from: Int, to: Int, kind: Glide, fifths: Int): List<Int> {
        val all = if (to > from) (from + 1 until to).toList() else (to + 1 until from).reversed().toList()
        if (kind == Glide.SLIDE) return all
        val tonic = (fifths * Timelines.FIFTH).mod(Timelines.OCTAVE)
        return all.filter { (it - tonic).mod(Timelines.OCTAVE) in Timelines.MAJOR_SCALE }
    }

    /**
     * How late each note of [chord] starts, by pitch, if it's an arpeggio: one after another from the lowest (or,
     * rolled down, the highest), [Timelines.ARPEGGIO_STEP] apart, or closer when the [room] it has (its length, less
     * any grace notes) is too short for that, so they all start before it ends, and end together.
     */
    private fun rolled(chord: NoteEvent, room: Int): Map<Int, Int> {
        val arpeggio = chord.arpeggio ?: return emptyMap()
        val pitches = chord.notes.map { it.pitch.midi }.distinct().sorted()
        val order = if (arpeggio == Arpeggio.DOWN) pitches.reversed() else pitches
        val step = minOf(Timelines.ARPEGGIO_STEP, room / order.size)
        return order.withIndex().associate { (i, pitch) -> pitch to i * step }
    }

    /**
     * How much of a note [length] long its [graces] take: an acciaccatura a thirty-second note each, played on the
     * beat, but never more than half; an appoggiatura half of it, whatever their number.
     */
    private fun graceTime(graces: List<Grace>, length: Int): Int = when {
        graces.isEmpty() -> 0
        graces.first().slashed -> minOf(graces.size * Timelines.ACCIACCATURA, length / 2)
        else -> length / 2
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
