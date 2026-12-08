package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Event
import org.soscore.model.Grace
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.Step

class GraceEditsTest {
    private val n = Notation()

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    private fun graces(score: Score, e: Event) =
        score.parts[0].measures.flatMap { m -> m.staves[0].events }.filterIsInstance<NoteEvent>().single {
            it.id == e.id
        }.graces

    private fun note(e: Event): Set<ElementRef> = setOf(ElementRef.NoteRef(e.id, 0))

    @Test
    fun `a grace note is added at its note's pitch, selected, and moved as a note is`() {
        val s = n.score("C5q D5q E5h")
        val c = s.find("C5q")
        val added = done(GraceEdits.add(slashed = true), s, note(c))
        assertEquals("Added acciaccatura", added.done)
        assertEquals(listOf(Grace(listOf(Pitch(Step.C, 5)))), graces(added.score, c))
        assertEquals(setOf<ElementRef>(ElementRef.GraceRef(c.id, 0, 0)), added.selection)
        val up = done(NoteEdits.stepUp, added.score, added.selection)
        assertEquals(listOf(Pitch(Step.D, 5)), graces(up.score, c).single().pitches)
        val sharp = done(NoteEdits.sharpen, up.score, up.selection)
        assertEquals(listOf(Pitch(Step.D, 5, 1)), graces(sharp.score, c).single().pitches)
        // Another goes next to the note, after the first.
        val second = done(GraceEdits.add(slashed = false), sharp.score, note(c))
        assertEquals(listOf(true, false), graces(second.score, c).map { it.slashed })
    }

    @Test
    fun `Delete removes the selected grace note, and a note's action removes all of them`() {
        val s = n.score("C5q D5q E5h")
        val c = s.find("C5q")
        var score = done(GraceEdits.add(slashed = true), s, note(c)).score
        score = done(GraceEdits.add(slashed = false), score, note(c)).score
        val selected = setOf<ElementRef>(ElementRef.GraceRef(c.id, 0, 0))
        val deleted = done(LengthEdits.deletion(score, selected), score, selected)
        assertEquals("Removed the acciaccatura", deleted.done)
        assertEquals(listOf(false), graces(deleted.score, c).map { it.slashed })
        assertEquals(listOf("Remove grace notes"), GraceEdits.available(deleted.score, note(c)).map { it.name })
        val all = done(GraceEdits.removeAll, deleted.score, note(c))
        assertEquals(emptyList(), graces(all.score, c))
    }

    @Test
    fun `a grace note goes before a note, not a rest, and stays on the first part of a note split over a barline`() {
        val s = n.score("C5h r:h", "D5w")
        val rest = s.find("r:h")
        assertEquals(
            "A grace note goes before a note. Select a note or chord.",
            assertIs<EditResult.Refused>(GraceEdits.add(true).apply(s, setOf(ElementRef.EventRef(rest.id)))).reason,
        )
        val split = n.score("C5h D5h", "E5w")
        val d = split.find("D5h")
        val score = done(GraceEdits.add(true), split, note(d)).score
        val longer = done(LengthEdits.longer, score, note(d)).score
        val parts = longer.parts[0].measures.flatMap { m ->
            m.staves[0].events.filter { Notation.text(it).startsWith("D5") }
        }.map { (it as NoteEvent).graces.size }
        assertEquals(listOf(1, 0), parts)
    }
}
