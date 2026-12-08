package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.StemDirection
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class InspectorTest {
    private val n = Notation()

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    @Test
    fun `a note shows its pitch, length, tie, stem and chord`() {
        val s = n.score("C5+E5q~ C5+E5q D5h")
        val chord = s.find("C5+E5q~")
        val note = assertIs<Inspection.OfNote>(Inspector.of(s, setOf(ElementRef.NoteRef(chord.id, 1))))
        assertEquals(Pitch(Step.E, 5), note.pitch)
        assertEquals(Duration.QUARTER, note.duration)
        assertEquals(true, note.tied)
        assertNull(note.stem)
        assertEquals(2, note.chord)
        val whole = assertIs<Inspection.OfChord>(Inspector.of(s, setOf(ElementRef.EventRef(chord.id))))
        assertEquals(listOf(Pitch(Step.C, 5), Pitch(Step.E, 5)), whole.pitches)
    }

    @Test
    fun `rests, ranges, signs and nothing`() {
        val s = n.score("C5q r:q D5h", "R")
        assertNull(Inspector.of(s, emptySet()))
        assertEquals(
            Inspection.OfRest(Duration.QUARTER, false),
            Inspector.of(s, setOf(ElementRef.EventRef(s.find("r:q").id))),
        )
        val range = assertIs<Inspection.OfRange>(Inspector.of(s, Ranges.all(s)))
        assertEquals(2, range.notes)
        assertEquals(2, range.rests)
        assertEquals(setOf(Duration.QUARTER, Duration.HALF, Duration.WHOLE), range.durations)
        val m = s.parts[0].measures[0].id
        assertEquals(
            Inspection.OfClef(Clef.TREBLE),
            Inspector.of(s, setOf(ElementRef.AttributeRef(m, AttributeKind.CLEF))),
        )
        assertEquals(
            Inspection.OfTime(TimeSignature.FOUR_FOUR),
            Inspector.of(s, setOf(ElementRef.AttributeRef(m, AttributeKind.TIME))),
        )
        assertEquals(Inspection.Other, Inspector.of(s, setOf(ElementRef.TextRef(org.soscore.layout.TextKind.TITLE))))
    }

    @Test
    fun `a grace note shows its pitch, which the inspector's pitch changes`() {
        val s = n.score("C5h D5h")
        val c = s.find("C5h")
        val added = done(GraceEdits.add(slashed = true), s, setOf(ElementRef.NoteRef(c.id, 0)))
        val grace = added.selection.single()
        assertEquals(
            Inspection.OfGrace(
                Pitch(Step.C, 5),
                slashed = true,
                chord = 1,
                key = org.soscore.model.KeySignature.C_MAJOR,
            ),
            Inspector.of(added.score, added.selection),
        )
        val changed = done(Inspector.pitch(Pitch(Step.A, 4, Pitch.FLAT)), added.score, setOf(grace))
        assertEquals("Changed to A flat 4", changed.done)
        val event = changed.score.find("C5h") as NoteEvent
        assertEquals(listOf(Pitch(Step.A, 4, Pitch.FLAT)), event.graces.single().pitches)
        assertEquals(Pitch(Step.C, 5), event.notes.single().pitch, "the main note is left as it was")
    }

    @Test
    fun `setting a pitch sets the notes tied to it too`() {
        val s = n.score("C5h~ C5h")
        val first = s.find("C5h~")
        val result = done(Inspector.pitch(Pitch(Step.F, 4, Pitch.SHARP)), s, setOf(ElementRef.NoteRef(first.id, 0)))
        assertEquals(listOf("F#4h~ F#4h"), result.score.staffText())
        assertEquals("Changed to F sharp 4", result.done)
    }

    @Test
    fun `stems are set, cycled with X, and left to the layout again`() {
        val s = n.score("C5q D5q E5h")
        val ref = ElementRef.NoteRef(s.find("C5q").id, 0)
        val up = done(Inspector.nextStem(s, setOf(ref)), s, setOf(ref)).score
        assertEquals(StemDirection.UP, (up.find("C5q") as NoteEvent).stem)
        val down = done(Inspector.nextStem(up, setOf(ref)), up, setOf(ref)).score
        assertEquals(StemDirection.DOWN, (down.find("C5q") as NoteEvent).stem)
        val auto = done(Inspector.nextStem(down, setOf(ref)), down, setOf(ref))
        assertNull((auto.score.find("C5q") as NoteEvent).stem)
        assertEquals("Stem left to the layout", auto.done)
    }

    @Test
    fun `a set stem stays with a note split over a barline`() {
        val s = n.score("C5h. D5q", "R")
        val d = s.find("D5q")
        val ref = ElementRef.NoteRef(d.id, 0)
        val down = done(Inspector.stem(StemDirection.DOWN), s, setOf(ref)).score
        val longer = done(LengthEdits.value(NoteValue.HALF), down, setOf(ref)).score
        val split = longer.parts[0].measures.flatMap { it.staves[0].events }.filterIsInstance<NoteEvent>().filter {
            it.notes[0].pitch.step ==
                Step.D
        }
        assertEquals(listOf(StemDirection.DOWN, StemDirection.DOWN), split.map { it.stem })
    }
}
