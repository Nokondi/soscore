package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class LengthEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selected: Event): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, setOf(ref(selected)), IdSource.counting()))

    private fun refused(edit: Edit, score: Score, selected: Event): String =
        assertIs<EditResult.Refused>(edit.apply(score, setOf(ref(selected)), IdSource.counting())).reason

    private val half = LengthEdits.value(NoteValue.HALF)

    @Test
    fun `a longer note takes the time of the rests after it, and the measures after stay as they were`() {
        val s = n.score("C5q r:q r:h", "D5w")
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5h r:h", "D5w"), result.score.staffText())
        assertSame(s.parts[0].measures[1], result.score.parts[0].measures[1])
        assertEquals("Changed to a half note", result.done)
    }

    @Test
    fun `a note made longer across a barline is tied over it, taking the rests on the other side`() {
        val s = n.score("C5h D5h", "R", "E5w")
        val result = done(LengthEdits.value(NoteValue.WHOLE), s, s.find("D5h"))
        assertEquals(listOf("C5h D5h~", "D5h r:h", "E5w"), result.score.staffText())
        assertSame(s.parts[0].measures[2], result.score.parts[0].measures[2], "past the rest it took, nothing changes")
        assertEquals("Changed to a whole note. Tied over the barline", result.done)
    }

    @Test
    fun `with no rests to take, later notes move along, and a measure is added at the end`() {
        val s = n.score("C5q D5q E5q F5q", "G5q A5q B5q C6q", final = true)
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5h D5q E5q", "F5q G5q A5q B5q", "C6q r:q r:h"), result.score.staffText())
        assertEquals(
            "Changed to a half note. Later notes on this staff moved along by a quarter. 1 measure added at the end",
            result.done,
        )
        // The final barline moves to the new last measure.
        assertEquals(
            listOf(Barline.REGULAR, Barline.REGULAR, Barline.FINAL),
            result.score.parts[0].measures.map {
                it.endBarline
            },
        )
    }

    @Test
    fun `rests at the end of the score make room before a measure is added`() {
        val s = n.score("C5q D5q E5q F5q", "G5h r:h")
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5h D5q E5q", "F5q G5h r:q"), result.score.staffText())
    }

    @Test
    fun `a shorter note leaves rests that show the beats`() {
        val s = n.score("C5h D5h")
        val result = done(LengthEdits.value(NoteValue.EIGHTH), s, s.find("C5h"))
        assertEquals(listOf("C5e r:e r:q D5h"), result.score.staffText())
    }

    @Test
    fun `a dot makes a note longer, moving the next note along, and the rests at the end give way`() {
        val s = n.score("C5q D5q r:h")
        val result = done(LengthEdits.addDot, s, s.find("C5q"))
        assertEquals(listOf("C5q. D5q r:e r:q"), result.score.staffText())
        // Taking the dot off leaves an eighth rest: a shorter note never pulls the notes after it back.
        val undotted = done(LengthEdits.removeDot, result.score, result.score.find("C5q."))
        assertEquals(listOf("C5q r:e D5q r:e r:q"), undotted.score.staffText())
    }

    @Test
    fun `each staff of a grand staff changes on its own`() {
        val s = n.score("C5q D5q E5q F5q | C3w", "G5w | G2w")
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5h D5q E5q", "F5q G5h.~", "G5q r:q r:h"), result.score.staffText(staff = 0))
        assertEquals(listOf("C3w", "G2w", "R"), result.score.staffText(staff = 1))
        assertSame(s.parts[0].measures[0].staves[1], result.score.parts[0].measures[0].staves[1])
    }

    @Test
    fun `measures added at the end get rests in every other part`() {
        val score = n.score("C5q D5q E5q F5q")
        val s = Score(ScoreMetadata(), score.parts + n.part("Cello", listOf("C3w")))
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5h D5q E5q", "F5q r:q r:h"), result.score.staffText(part = 0))
        assertEquals(listOf("C3w", "R"), result.score.staffText(part = 1))
    }

    @Test
    fun `a pickup stays a pickup`() {
        val s = n.score("C5q", "D5w", pickup = true)
        val result = done(half, s, s.find("C5q"))
        assertEquals(listOf("C5q~", "C5q D5h.~", "D5q r:q r:h"), result.score.staffText())
        assertTrue(result.score.parts[0].measures[0].pickup)
    }

    @Test
    fun `rests change length the same way, and a measure rest can be shortened`() {
        val s = n.score("R", "C5w")
        val result = done(LengthEdits.value(NoteValue.QUARTER), s, s.find("R"))
        assertEquals(listOf("r:q r:q r:h", "C5w"), result.score.staffText())
    }

    @Test
    fun `lengths that can't be made say why`() {
        val s = n.score("C5w", "D5t D5t D5t D5t D5t D5t D5t D5t r:h.")
        assertEquals("It's already a whole note.", refused(LengthEdits.value(NoteValue.WHOLE), s, s.find("C5w")))
        assertEquals("A whole note is as long as notes go.", refused(LengthEdits.longer, s, s.find("C5w")))
        assertEquals("A thirty-second note is as short as notes go.", refused(LengthEdits.shorter, s, s.find("D5t")))
        assertEquals(LengthEdits.SELECT_A_NOTE_OR_REST, assertIs<EditResult.Refused>(half.apply(s, emptySet())).reason)
    }

    @Test
    fun `delete turns a note into a rest, and the tie into it goes`() {
        val s = n.score("C5h~ C5h")
        val second = s.parts[0].measures[0].staves[0].events[1]
        val result = done(LengthEdits.deletion(s, setOf(ref(second))), s, second)
        assertEquals(listOf("C5h r:h"), result.score.staffText())
        assertEquals(setOf<ElementRef>(ElementRef.EventRef(second.id)), result.selection)
        assertEquals("Turned into a rest", result.done)
    }

    @Test
    fun `delete takes a selected note out of its chord`() {
        val s = n.score("C5+E5+G5w")
        val chord = s.find("C5+E5+G5w")
        val selected = setOf<ElementRef>(ElementRef.NoteRef(chord.id, 1))
        val edit = LengthEdits.deletion(s, selected)
        assertEquals("Remove from chord", edit.name)
        val result = assertIs<EditResult.Done>(edit.apply(s, selected))
        assertEquals(listOf("C5+G5w"), result.score.staffText())
    }

    @Test
    fun `notes and rests offer their edits as actions, named for what they'd do`() {
        val s = n.score("C5q. r:e r:h")
        assertEquals(
            listOf(
                "Move up a step", "Move down a step", "Move up an octave", "Move down an octave", "Sharpen", "Flatten",
                "Add tie", "Make longer", "Make shorter", "Remove dot", "Turn into rest", "Swap with previous",
                "Swap with next", "Make duplet", "Make quadruplet",
            ),
            Edits.available(s, setOf(ref(s.find("C5q.")))).map { it.name },
        )
        assertEquals(
            listOf(
                "Make longer",
                "Make shorter",
                "Add dot",
                "Turn into a note",
                "Swap with previous",
                "Swap with next",
                "Make triplet",
                "Make quintuplet",
                "Make sextuplet",
            ),
            Edits.available(s, setOf(ref(s.find("r:h")))).map { it.name },
        )
    }

    @Test
    fun `a letter turns a rest into that note, in the octave nearest the note before`() {
        val s = n.score("E4h r:h")
        val rest = s.find("r:h")
        val result = done(NoteEdits.letter(Step.C), s, rest)
        assertEquals(listOf("E4h C4h"), result.score.staffText())
        assertEquals(setOf<ElementRef>(ElementRef.NoteRef(rest.id, 0)), result.selection)
    }

    @Test
    fun `a measure rest becomes a note as long as the measure, and a letter changes a note's pitch`() {
        val s = n.score("R", time = TimeSignature(3, 4))
        assertEquals(listOf("B4h."), done(LengthEdits.toNote(), s, s.find("R")).score.staffText())
        val note = n.score("E5q r:q r:q", time = TimeSignature(3, 4))
        assertEquals(listOf("B4q r:q r:q"), done(NoteEdits.letter(Step.B), note, note.find("E5q")).score.staffText())
    }
}
