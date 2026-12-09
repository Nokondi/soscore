package org.soscore.editing

import org.soscore.layout.AttributeKind
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Lyric
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.StemDirection
import org.soscore.model.TimeSignature

/** What the inspector shows of the selection: its kind, and the properties that can be changed. */
sealed interface Inspection {
    /** One note, alone or in a chord of [chord] notes. */
    data class OfNote(
        val pitch: Pitch,
        val duration: Duration,
        val tied: Boolean,
        val stem: StemDirection?,
        val chord: Int,
        /** The key signature in force at the note, which gives a letter its sharp or flat. */
        val key: KeySignature = KeySignature.C_MAJOR,
    ) : Inspection

    /** A syllable of the lyrics: [lyric], with its text, verse, place in its word, and whether it's held. */
    data class OfLyric(val lyric: Lyric) : Inspection

    /** One note of a grace note or grace chord of [chord] notes, before its main note, in [key]. */
    data class OfGrace(val pitch: Pitch, val slashed: Boolean, val chord: Int, val key: KeySignature) : Inspection

    /** A whole chord: its [pitches], lowest first. */
    data class OfChord(val pitches: List<Pitch>, val duration: Duration, val tied: Boolean, val stem: StemDirection?) :
        Inspection

    /** A rest; a [fullMeasure] rest fills its measure. */
    data class OfRest(val duration: Duration, val fullMeasure: Boolean) : Inspection

    /**
     * A range, or several notes and rests: how many of each, and the [durations] and [stems] among them, so a
     * control shows one when they share it and none when they're mixed.
     */
    data class OfRange(val notes: Int, val rests: Int, val durations: Set<Duration>, val stems: Set<StemDirection?>) :
        Inspection

    data class OfClef(val clef: Clef) : Inspection

    data class OfKey(val key: KeySignature) : Inspection

    data class OfTime(val time: TimeSignature) : Inspection

    /** A barline, as [barline], or a start repeat, as [startRepeat]. */
    data class OfBarline(val barline: Barline, val startRepeat: Boolean) : Inspection

    data class OfDirection(val content: DirectionContent) : Inspection

    /** Something with no properties to change here, such as the title: it's only described. */
    data object Other : Inspection
}

/** The inspector's view of the selection, and the edits it makes besides those the keys and palette make. */
object Inspector {
    /** What [selection] is in [score], or null if nothing is selected. */
    fun of(score: Score, selection: Set<ElementRef>): Inspection? {
        val first = selection.firstOrNull() ?: return null
        val lines = score.staffLines()
        val events = selectedEvents(lines, selection).map { it.event }
        return when {
            first is ElementRef.GraceRef -> grace(score, lines, first)

            first is ElementRef.LyricRef -> LyricEdits.selected(score, selection)?.let { Inspection.OfLyric(it.second) }
                ?: Inspection.Other

            first is ElementRef.RangeRef || events.size > 1 -> range(events)

            first is ElementRef.NoteRef || first is ElementRef.EventRef -> event(
                score,
                lines,
                first,
                events.firstOrNull(),
            )

            else -> mark(score, first)
        }
    }

    private fun range(events: List<Event>): Inspection = Inspection.OfRange(
        notes = events.count { it is NoteEvent },
        rests = events.count { it is RestEvent },
        durations = events.mapTo(mutableSetOf()) { it.duration },
        stems = events.filterIsInstance<NoteEvent>().mapTo(mutableSetOf()) { it.stem },
    )

    private fun event(score: Score, lines: List<StaffLine>, ref: ElementRef, event: Event?): Inspection = when (event) {
        null -> Inspection.Other

        is RestEvent -> Inspection.OfRest(event.duration, event.fullMeasure)

        is NoteEvent -> {
            val index = (ref as? ElementRef.NoteRef)?.noteIndex ?: if (event.notes.size == 1) 0 else -1
            val note = event.notes.getOrNull(index)
            if (note == null) {
                Inspection.OfChord(
                    event.notes.map { it.pitch }.sortedBy { it.diatonicIndex },
                    event.duration,
                    event.notes.all { it.tiedToNext },
                    event.stem,
                )
            } else {
                val at = lines.note(event.id, index)
                val key = at?.let { score.keyAt(it.place.part, it.place.measure) } ?: KeySignature.C_MAJOR
                Inspection.OfNote(note.pitch, event.duration, note.tiedToNext, event.stem, event.notes.size, key)
            }
        }
    }

    /** The grace note [ref]: its pitch, which [pitch] changes as it does a note's, in the key at its main note. */
    private fun grace(score: Score, lines: List<StaffLine>, ref: ElementRef.GraceRef): Inspection {
        val at = lines.event(ref.eventId) ?: return Inspection.Other
        val grace = (at.event as? NoteEvent)?.graces?.getOrNull(ref.grace) ?: return Inspection.Other
        val pitch = grace.pitches.getOrNull(ref.noteIndex) ?: return Inspection.Other
        val key = score.keyAt(at.place.part, at.place.measure)
        return Inspection.OfGrace(pitch, grace.slashed, grace.pitches.size, key)
    }

    private fun mark(score: Score, ref: ElementRef): Inspection {
        val measureId = (ref as? ElementRef.AttributeRef)?.measureId ?: (ref as? ElementRef.BarlineRef)?.measureId
        val measure = measureId?.let { id -> score.measureIndex(id)?.let { (p, m) -> score.parts[p].measures[m] } }
        return when {
            ref is ElementRef.DirectionRef ->
                score.findDirection(ref.directionId)?.let { Inspection.OfDirection(it.direction.content) }

            measure == null -> null

            ref is ElementRef.BarlineRef -> Inspection.OfBarline(measure.endBarline, ref.start)

            ref is ElementRef.AttributeRef -> attribute(measure, ref)

            else -> null
        } ?: Inspection.Other
    }

    private fun attribute(measure: Measure, ref: ElementRef.AttributeRef): Inspection? = when (ref.kind) {
        AttributeKind.CLEF -> measure.staves.getOrNull(ref.staff)?.clef?.let { Inspection.OfClef(it) }
        AttributeKind.KEY -> measure.key?.let { Inspection.OfKey(it) }
        AttributeKind.TIME -> measure.time?.let { Inspection.OfTime(it) }
    }

    /** Sets the selected note to [pitch], and the notes tied to it, as the inspector's pitch controls do. */
    fun pitch(pitch: Pitch): Edit = PitchEdit(
        "Change pitch",
        "Changed to ${Descriptions.pitch(pitch)}",
        { _, _ -> pitch },
        { "${Descriptions.pitch(it)} can't be changed that way." },
    )

    /** Points the stems of the selected notes and chords [stem], or leaves them to the layout, if null. */
    fun stem(stem: StemDirection?): Edit = Stem(stem)

    /**
     * What the X key does: the next stem direction after the first selected note's, from automatic to up, to down,
     * and back to automatic.
     */
    fun nextStem(score: Score, selection: Set<ElementRef>): Edit {
        val current = selectedEvents(score.staffLines(), selection).firstNotNullOfOrNull {
            it.event as? NoteEvent
        }?.stem
        return stem(
            when (current) {
                null -> StemDirection.UP
                StemDirection.UP -> StemDirection.DOWN
                StemDirection.DOWN -> null
            },
        )
    }
}

private class Stem(private val stem: StemDirection?) : Edit {
    override val name = when (stem) {
        StemDirection.UP -> "Stem up"
        StemDirection.DOWN -> "Stem down"
        null -> "Automatic stem"
    }

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val notes = selectedEvents(score.staffLines(), selection).mapNotNull { it.event as? NoteEvent }
        if (notes.isEmpty()) return EditResult.Refused(NoteEdits.SELECT_A_NOTE)
        val changes: Map<ElementId, Event> = notes.filter {
            it.stem != stem
        }.associate { it.id to it.copy(stem = stem) }
        if (changes.isEmpty()) return EditResult.Refused("The stem is already that way.")
        val done = when (stem) {
            StemDirection.UP -> "Stem up"
            StemDirection.DOWN -> "Stem down"
            null -> "Stem left to the layout"
        }
        return EditResult.Done(score.replacingEvents(changes), selection, done)
    }
}
