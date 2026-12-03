package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.soscore.layout.ElementRef
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class EditSessionTest {
    private val f = NoteEvent(ElementId("f"), listOf(Note(Pitch(Step.F, 4))), Duration.WHOLE)
    private val score = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Flute",
                listOf(Measure.singleStaff(ElementId("m"), listOf(f), Clef.TREBLE, time = TimeSignature(4, 4))),
            ),
        ),
    )
    private val selected = setOf(ElementRef.NoteRef(f.id, 0))

    private fun EditSession.pitch() = (score.parts[0].measures[0].staves[0].events[0] as NoteEvent).notes[0].pitch

    @Test
    fun `undo and redo go back and forth through edits, with the selection`() {
        val session = EditSession(score)
        session.select(selected)
        assertEquals("Moved up a step. G 4, whole note, beat 1, measure 1", session.perform(NoteEdits.stepUp))
        assertEquals("Move up a step", session.undoName)

        session.select(emptySet())
        assertEquals("Undid move up a step. F 4, whole note, beat 1, measure 1", session.undo())
        assertSame(score, session.score, "undo puts back the very same score")
        assertEquals(selected, session.selection, "and what was selected when the edit was made")
        assertEquals("Move up a step", session.redoName)

        assertEquals("Redid move up a step. G 4, whole note, beat 1, measure 1", session.redo())
        assertEquals(Pitch(Step.G, 4), session.pitch())
        assertEquals("Nothing to redo.", session.redo())
    }

    @Test
    fun `a new edit clears what could be redone, and a refused one changes nothing`() {
        val session = EditSession(score)
        session.select(selected)
        session.perform(NoteEdits.stepUp)
        session.undo()
        session.perform(NoteEdits.sharpen)
        assertNull(session.redoName)

        assertEquals("Not tied to the next note.", session.perform(NoteEdits.removeTie))
        assertEquals("Sharpen", session.undoName, "a refused edit isn't added to the history")
    }

    @Test
    fun `the history keeps the last hundred edits`() {
        val session = EditSession(score)
        session.select(selected)
        repeat(EditSession.HISTORY + 5) { session.perform(if (it % 2 == 0) NoteEdits.stepUp else NoteEdits.stepDown) }
        repeat(EditSession.HISTORY) { session.undo() }
        assertEquals("Nothing to undo.", session.undo())
        assertEquals(Pitch(Step.G, 4), session.pitch(), "back to the score before the hundredth edit from the end")
    }

    @Test
    fun `changes since the last save are unsaved, and undoing back to the saved score leaves none`() {
        val session = EditSession(score)
        assertEquals(false, session.unsaved)
        session.select(selected)
        session.perform(NoteEdits.stepUp)
        assertEquals(true, session.unsaved)
        session.markSaved(session.score)
        assertEquals(false, session.unsaved)
        session.undo()
        assertEquals(true, session.unsaved, "the saved score was the edited one")
        session.redo()
        assertEquals(false, session.unsaved)
    }
}
