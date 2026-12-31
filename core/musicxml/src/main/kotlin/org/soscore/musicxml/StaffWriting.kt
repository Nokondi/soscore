package org.soscore.musicxml

import org.soscore.model.AccidentalState
import org.soscore.model.BeamType
import org.soscore.model.Beaming
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.Grace
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.Placement
import org.soscore.model.RestEvent
import org.soscore.model.Stems

/** Writes one staff of one measure: its notes and rests, with its directions placed among them. */
internal object StaffWriting {

    /** Writes staff [s] of [m], measure [index] of the part. Returns how long it is, in ticks. */
    fun write(xml: Xml, p: PartWriter, index: Int, m: Measure, s: Int, events: List<Event>): Int {
        // The directions, and the hairpins stopping here, each written given its offset from where it's written.
        val stops = p.hairpinStops[index to s].orEmpty().map { (offset, number) ->
            offset to { x: Xml, from: Int -> x.hairpinStop(p, s, number, offset - from) }
        }
        val pedals = p.pedalStops[index to s].orEmpty().map { (offset, pedal) ->
            offset to { x: Xml, from: Int -> x.pedal(p, s, pedal, "stop", offset - from) }
        }
        val own = m.directions.filter { it.staff == s }.map { d ->
            d.offset to { x: Xml, from: Int -> x.direction(p, d, d.offset - from) }
        }
        // Where one pedal comes up as the next goes down, the one coming up first.
        val directions = (stops + pedals + own).sortedBy { it.first }.toMutableList()
        val accidentals = AccidentalState(p.key)
        // Each beamed note's beams, by event, worked out as the layout does.
        val beamGroups = Beaming.groups(events, p.time, m.pickup)
        val beams = beamGroups.flatMap { group -> group.zip(Beaming.beams(group.map { events[it] })) }.toMap()
        val tuplets = tupletMarks(events, beamGroups)
        // Every stem is written the way it's drawn, as other programs expect; reading keeps only the set ones.
        val stems = Stems.drawnUp(events, p.clefs[s], p.time, m.pickup)
        var position = 0
        for ((index, event) in events.withIndex()) {
            val length = p.length(event)
            // Directions from here until the next event go before this one, offset into it if need be.
            val (now, later) = directions.partition { it.first < position + length }
            now.forEach { (_, write) -> write(xml, position) }
            directions.retainAll(later)
            when (event) {
                is RestEvent -> xml.rest(p, event, s, length, tuplets[index])

                is NoteEvent -> xml.notes(
                    p,
                    event,
                    s,
                    accidentals,
                    beams[index].orEmpty(),
                    stems[index],
                    tuplets[index],
                )
            }
            position += length
        }
        directions.forEach { (_, write) -> write(xml, position) }
        return position
    }

    private fun Xml.rest(p: PartWriter, rest: RestEvent, s: Int, length: Int, tuplet: TupletMark?) = tag("note") {
        tag("rest", "measure" to if (rest.fullMeasure) "yes" else null)
        text("duration", p.units(length))
        text("voice", voice(s))
        durationType(rest.duration)
        timeModification(rest.duration)
        if (p.part.staves > 1) text("staff", s + 1)
        notations(tieStop = false, tieStart = false, emptyList(), tuplet, NoteMarks(rest.articulations))
        p.tiedIn[s].clear()
    }

    private fun Xml.notes(
        p: PartWriter,
        event: NoteEvent,
        s: Int,
        accidentals: AccidentalState,
        beams: List<BeamType>,
        stemUp: Boolean?,
        tuplet: TupletMark?,
    ) {
        val tiedIn = p.tiedIn[s].toSet()
        val slurs = p.slurMarks[event.id].orEmpty()
        val stem = stemUp?.takeIf { Stems.hasStem(event) }?.let { if (it) "up" else "down" }
        for (grace in event.graces) grace(p, grace, s, accidentals)
        event.notes.forEachIndexed { i, note ->
            note(
                p,
                event,
                note,
                s,
                chord = i > 0,
                tieStop = note.pitch in tiedIn,
                accidentals.accidentalFor(note.pitch, tiedOver = note.pitch in tiedIn),
                // Beams and tuplet marks go on a chord's first note only.
                if (i == 0) beams else emptyList(),
                stem,
                tuplet.takeIf { i == 0 },
                // Slurs too.
                if (i == 0) slurs else emptyList(),
            )
        }
        p.tiedIn[s].clear()
        p.tiedIn[s] += event.notes.filter { it.tiedToNext }.map { it.pitch }
    }

    @Suppress("LongParameterList") // One note's facts; a holder class would only rename them.
    private fun Xml.note(
        p: PartWriter,
        event: NoteEvent,
        note: Note,
        s: Int,
        chord: Boolean,
        tieStop: Boolean,
        accidental: Int?,
        beams: List<BeamType>,
        stem: String?,
        tuplet: TupletMark?,
        slurs: List<Pair<String, Int>>,
    ) =
        tag("note") {
            if (chord) tag("chord")
            tag("pitch") {
                text("step", note.pitch.step.name)
                if (note.pitch.alter != 0) text("alter", note.pitch.alter)
                text("octave", note.pitch.octave)
            }
            text("duration", p.units(event.duration.ticks))
            if (tieStop) tag("tie", "type" to "stop")
            if (note.tiedToNext) tag("tie", "type" to "start")
            text("voice", voice(s))
            durationType(event.duration)
            accidental?.let { text("accidental", ACCIDENTALS.getValue(it)) }
            timeModification(event.duration)
            stem?.let { text("stem", it) }
            if (p.part.staves > 1) text("staff", s + 1)
            beams.forEachIndexed { level, type -> text("beam", BEAM_TYPES.getValue(type), "number" to "${level + 1}") }
            // A chord's articulations go on its first note, as its slurs do; its arpeggio on every note, as it's
            // usually written.
            val articulations = if (chord) emptySet() else event.articulations
            val glides = p.glideMarks[event.id to event.notes.indexOf(note)].orEmpty()
            notations(tieStop, note.tiedToNext, slurs, tuplet, NoteMarks(articulations, event.arpeggio, glides))
            // A chord's lyrics go on its first note.
            if (!chord) lyrics(event)
        }

    /** [grace] as `<note>`s with `<grace>`, before the note it goes before: a grace chord's further notes `<chord>`. */
    private fun Xml.grace(p: PartWriter, grace: Grace, s: Int, accidentals: AccidentalState) =
        grace.pitches.forEachIndexed { i, pitch ->
            tag("note") {
                tag("grace", "slash" to if (grace.slashed) "yes" else null)
                if (i > 0) tag("chord")
                tag("pitch") {
                    text("step", pitch.step.name)
                    if (pitch.alter != 0) text("alter", pitch.alter)
                    text("octave", pitch.octave)
                }
                text("voice", voice(s))
                text("type", TYPES.getValue(grace.value))
                accidentals.accidentalFor(pitch)?.let { text("accidental", ACCIDENTALS.getValue(it)) }
                text("stem", "up")
                if (p.part.staves > 1) text("staff", s + 1)
            }
        }

    private fun Xml.durationType(d: Duration) {
        text("type", TYPES.getValue(d.value))
        repeat(d.dots) { tag("dot") }
    }

    private fun Xml.direction(p: PartWriter, d: Direction, offset: Int) {
        val chord = d.content as? DirectionContent.ChordSymbol
        if (chord != null) {
            val staff = (d.staff + 1).takeIf { p.part.staves > 1 }
            return harmony(chord, placementOf(d.placement), p.units(offset), staff)
        }
        tag("direction", "placement" to placementOf(d.placement)) {
            when (val c = d.content) {
                is DirectionContent.Dynamic -> tag("direction-type") {
                    tag("dynamics") { tag(c.mark.name.lowercase()) }
                }

                is DirectionContent.Text -> tag("direction-type") { words("words", c.text) }

                is DirectionContent.Tempo -> tempo(c)

                is DirectionContent.Hairpin -> tag("direction-type") {
                    val type = if (c.crescendo) "crescendo" else "diminuendo"
                    tag("wedge", "type" to type, "number" to "${p.hairpinNumbers[d.id] ?: 1}")
                }

                is DirectionContent.Pedal -> pedalType(c, "start")

                is DirectionContent.ChordSymbol -> error("Written as <harmony>, above")
            }
            if (offset != 0) text("offset", p.units(offset))
            if (p.part.staves > 1) text("staff", d.staff + 1)
            (d.content as? DirectionContent.Tempo)?.let { t -> soundTempo(t)?.let { tag("sound", "tempo" to it) } }
        }
    }

    /** Where a hairpin numbered [number] on staff [s] stops, [offset] past where it's written. */
    private fun Xml.hairpinStop(p: PartWriter, s: Int, number: Int, offset: Int) = tag("direction") {
        tag("direction-type") { tag("wedge", "type" to "stop", "number" to "$number") }
        if (offset != 0) text("offset", p.units(offset))
        if (p.part.staves > 1) text("staff", s + 1)
    }

    private fun Xml.tempo(t: DirectionContent.Tempo) {
        if (t.text.isNotEmpty()) tag("direction-type") { words("words", t.text) }
        val beat = t.beat ?: return
        tag("direction-type") {
            tag("metronome") {
                text("beat-unit", TYPES.getValue(beat.value))
                repeat(beat.dots) { tag("beat-unit-dot") }
                text("per-minute", t.perMinute ?: return@tag)
            }
        }
    }

    /** Playback speed in quarter notes per minute, as `<sound tempo>` wants it; null without a metronome mark. */
    private fun soundTempo(t: DirectionContent.Tempo): String? {
        val beat = t.beat ?: return null
        val perMinute = t.perMinute ?: return null
        val quarters = perMinute.toDouble() * beat.ticks / Duration.TICKS_PER_QUARTER
        return if (quarters % 1.0 ==
            0.0
        ) {
            quarters.toInt().toString()
        } else {
            "%.2f".format(java.util.Locale.ROOT, quarters)
        }
    }

    /** First voice on staff 1, voice 5 on staff 2, as other notation apps number them. */
    private fun voice(staff: Int) = if (staff == 0) "1" else "5"

    val TYPES = NoteReading.NOTE_TYPES.entries.associate { (name, value) -> value to name }

    private val ACCIDENTALS = mapOf(
        Pitch.DOUBLE_FLAT to "flat-flat",
        Pitch.FLAT to "flat",
        Pitch.NATURAL to "natural",
        Pitch.SHARP to "sharp",
        Pitch.DOUBLE_SHARP to "double-sharp",
    )

    private val BEAM_TYPES = mapOf(
        BeamType.BEGIN to "begin",
        BeamType.CONTINUE to "continue",
        BeamType.END to "end",
        BeamType.FORWARD_HOOK to "forward hook",
        BeamType.BACKWARD_HOOK to "backward hook",
    )
}
