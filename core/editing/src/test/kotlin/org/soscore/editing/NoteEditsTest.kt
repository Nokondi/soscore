package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import org.soscore.layout.ElementRef
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class NoteEditsTest {
    private var n = 0
    private fun id() = ElementId("e${n++}")
    private fun note(vararg pitches: Pitch, tied: Boolean = false) =
        NoteEvent(id(), pitches.map { Note(it, tied) }, Duration.HALF)
    private fun rest() = RestEvent(id(), Duration.HALF)
    private fun score(vararg measures: List<Event>, key: KeySignature = KeySignature.C_MAJOR) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                id(),
                "Flute",
                measures.mapIndexed { i, events ->
                    if (i == 0) {
                        Measure.singleStaff(id(), events, Clef.TREBLE, key, TimeSignature(2, 2))
                    } else {
                        Measure.singleStaff(id(), events)
                    }
                },
            ),
        ),
    )

    private fun Score.events(): List<NoteEvent> =
        parts[0].measures.flatMap { m -> m.staves[0].events.filterIsInstance<NoteEvent>() }

    private fun Score.pitches(): List<List<Pitch>> = events().map { e -> e.notes.map { it.pitch } }

    private fun done(edit: Edit, score: Score, vararg selected: ElementRef): Score =
        assertIs<EditResult.Done>(edit.apply(score, selected.toSet())).score

    private fun refused(edit: Edit, score: Score, vararg selected: ElementRef): String =
        assertIs<EditResult.Refused>(edit.apply(score, selected.toSet())).reason

    private fun ref(e: Event, i: Int = 0) = ElementRef.NoteRef(e.id, i)

    @Test
    fun `a step up or down takes the key signature's sharp or flat`() {
        val e = note(Pitch(Step.E, 4))
        val c = note(Pitch(Step.C, 4))
        val d = score(listOf(e, c), key = KeySignature(2))
        // In D major, the step above E is F sharp, and the step below C is B natural.
        assertEquals(Pitch(Step.F, 4, Pitch.SHARP), done(NoteEdits.stepUp, d, ref(e)).pitches()[0][0])
        assertEquals(Pitch(Step.B, 3), done(NoteEdits.stepDown, d, ref(c)).pitches()[1][0])
    }

    @Test
    fun `an octave keeps the accidental, and notes stay within the range`() {
        val fSharp = note(Pitch(Step.F, 4, Pitch.SHARP))
        val s = score(listOf(fSharp))
        assertEquals(Pitch(Step.F, 5, Pitch.SHARP), done(NoteEdits.octaveUp, s, ref(fSharp)).pitches()[0][0])

        val top = note(Pitch(Step.B, Pitch.MAX_OCTAVE))
        assertEquals("B 9 is as high as notes go.", refused(NoteEdits.stepUp, score(listOf(top)), ref(top)))
        val bottom = note(Pitch(Step.C, Pitch.MIN_OCTAVE))
        assertEquals("C 0 is as low as notes go.", refused(NoteEdits.octaveDown, score(listOf(bottom)), ref(bottom)))
    }

    @Test
    fun `sharpen and flatten change the accidental, up to double sharp and double flat`() {
        val f = note(Pitch(Step.F, 4))
        val s = score(listOf(f))
        assertEquals(Pitch(Step.F, 4, Pitch.SHARP), done(NoteEdits.sharpen, s, ref(f)).pitches()[0][0])
        assertEquals(Pitch(Step.F, 4, Pitch.FLAT), done(NoteEdits.flatten, s, ref(f)).pitches()[0][0])

        val most = note(Pitch(Step.F, 4, Pitch.DOUBLE_SHARP))
        assertEquals(
            "F double sharp 4 can't be sharpened further.",
            refused(NoteEdits.sharpen, score(listOf(most)), ref(most)),
        )
    }

    @Test
    fun `tied notes move together, across the barline, and other measures are left as they were`() {
        val g = Pitch(Step.G, 4)
        val first = note(g, tied = true)
        val second = note(g)
        val s = score(listOf(note(Pitch(Step.C, 5)), first), listOf(second, rest()), listOf(note(g), rest()))
        // Moving the second note of the tie moves the first as well.
        val moved = done(NoteEdits.stepUp, s, ref(second))
        assertEquals(listOf(Pitch(Step.C, 5), Pitch(Step.A, 4), Pitch(Step.A, 4), g), moved.pitches().map { it[0] })
        assertEquals(true, moved.events()[1].notes[0].tiedToNext, "still tied")
        assertSame(s.parts[0].measures[2], moved.parts[0].measures[2], "an untouched measure is the same object")
    }

    @Test
    fun `a chord moves as a whole, or one of its notes alone`() {
        val chord = note(Pitch(Step.C, 4), Pitch(Step.E, 4))
        val s = score(listOf(chord))
        assertEquals(
            listOf(Pitch(Step.D, 4), Pitch(Step.F, 4)),
            done(NoteEdits.stepUp, s, ElementRef.EventRef(chord.id)).pitches()[0],
        )
        assertEquals(listOf(Pitch(Step.C, 4), Pitch(Step.F, 4)), done(NoteEdits.stepUp, s, ref(chord, 1)).pitches()[0])
        // Two notes of a chord can't share a line or space.
        val second = note(Pitch(Step.C, 4), Pitch(Step.D, 4))
        assertEquals(
            "There's already a note there in this chord.",
            refused(NoteEdits.stepUp, score(listOf(second)), ref(second, 0)),
        )
    }

    @Test
    fun `a tie joins a note to the same pitch next, and is refused where there's none`() {
        val g = Pitch(Step.G, 4)
        val a = note(g)
        val b = note(g)
        val s = score(listOf(a), listOf(b, note(Pitch(Step.A, 4))))
        val tied = done(NoteEdits.addTie, s, ref(a))
        assertEquals(true, tied.events()[0].notes[0].tiedToNext)
        assertEquals(NoteEdits.removeTie, NoteEdits.tieOrUntie(tied, setOf(ref(a))), "a tied note's key unties it")
        assertEquals(false, done(NoteEdits.removeTie, tied, ref(a)).events()[0].notes[0].tiedToNext)

        assertEquals("Nothing to tie to: the next note isn't G 4.", refused(NoteEdits.addTie, s, ref(b)))
        val last = note(g)
        assertEquals(
            "Nothing to tie to: there's no note straight after this one.",
            refused(NoteEdits.addTie, score(listOf(last, rest())), ref(last)),
        )
    }

    @Test
    fun `edits need a note selected`() {
        val r = rest()
        val s = score(listOf(note(Pitch(Step.C, 5)), r))
        assertEquals(NoteEdits.SELECT_A_NOTE, refused(NoteEdits.stepUp, s, ElementRef.EventRef(r.id)))
        assertEquals(NoteEdits.SELECT_A_NOTE, refused(NoteEdits.addTie, s))
        assertEquals(emptyList(), NoteEdits.available(s, setOf(ElementRef.EventRef(r.id))))
        assertEquals(7, NoteEdits.available(s, setOf(ElementRef.EventRef(s.events()[0].id))).size)
    }
}
