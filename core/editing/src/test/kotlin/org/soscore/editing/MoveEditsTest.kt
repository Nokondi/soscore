package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score

class MoveEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selected: Event): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, setOf(ref(selected)), IdSource.counting()))

    @Test
    fun `a note swaps places with its neighbour, each keeping its length`() {
        val s = n.score("C5h D5q E5q")
        val result = done(MoveEdits.swapNext, s, s.find("C5h"))
        assertEquals(listOf("D5q C5h E5q"), result.score.staffText())
        assertEquals("Swapped with the next", result.done)
        assertEquals(listOf("D5q C5h E5q"), done(MoveEdits.swapPrevious, s, s.find("D5q")).score.staffText())
    }

    @Test
    fun `a swap across a barline rebalances both measures, tying over what no longer fits`() {
        val s = n.score("C5h. D5q", "E5h F5h")
        val result = done(MoveEdits.swapNext, s, s.find("D5q"))
        // E 5 now starts on beat 4 and lasts a half: a quarter in each measure, tied.
        assertEquals(listOf("C5h. E5q~", "E5q D5q F5h"), result.score.staffText())
        assertEquals("Swapped with the next. Tied over the barline", result.done)
    }

    @Test
    fun `ties into and out of the swapped notes are removed`() {
        val s = n.score("C5q~ C5q D5h")
        val tiedTo = s.parts[0].measures[0].staves[0].events[1]
        assertEquals(listOf("C5q D5h C5q"), done(MoveEdits.swapNext, s, tiedTo).score.staffText())
        val refused = assertIs<EditResult.Refused>(MoveEdits.swapNext.apply(s, setOf(ref(s.find("D5h")))))
        assertEquals("There's nothing after it to swap with.", refused.reason)
    }

    @Test
    fun `paste puts a copy in place of the selected note, taking the rests after it if it's longer`() {
        val s = n.score("C5q r:q r:h", "E5w")
        val copied = s.find("E5w")
        val result = done(MoveEdits.paste(copied), s, s.find("r:q"))
        // The whole note takes the half rest, and still needs a quarter, so the music after it moves along.
        assertEquals(listOf("C5q E5h.~", "E5q E5h.~", "E5q r:q r:h"), result.score.staffText())
        assertEquals(
            "Pasted. Tied over the barline. Later notes on this staff moved along by a quarter. " +
                "1 measure added at the end",
            result.done,
        )
    }

    @Test
    fun `a measure rest pasted in a tuplet takes the tuplet length it's pasted over, and keeps its fermata`() {
        val s = n.score("C5e.^3e D5s^3e E5e^3e F5q G5h", "R")
        val copied = (s.find("R") as RestEvent).copy(articulations = setOf(Articulation.FERMATA))
        val result = done(MoveEdits.paste(copied), s, s.find("C5e.^3e"))
        assertEquals(listOf("r:e.^3e D5s^3e E5e^3e F5q G5h", "R"), result.score.staffText())
        val pasted = result.score.parts[0].measures[0].staves[0].events[0]
        assertEquals(setOf(Articulation.FERMATA), pasted.articulations)
    }

    @Test
    fun `dragging a note several steps is one edit`() {
        val s = n.score("C5w")
        assertEquals(listOf("F5w"), done(NoteEdits.steps(3), s, s.find("C5w")).score.staffText())
        assertEquals("Move down 2 steps", NoteEdits.steps(-2).name)
    }

    @Test
    fun `a pasted note keeps its stem, and only its ID and ties are new`() {
        val s = n.score("C5q~ C5q r:h")
        val c = s.find("C5q~") as NoteEvent
        val copied = c.copy(stem = org.soscore.model.StemDirection.UP)
        val pasted = done(MoveEdits.paste(copied), s, s.find("r:h")).score.parts[0].measures[0].staves[0].events[2]
        assertEquals(copied.copy(id = pasted.id, notes = copied.notes.map { it.copy(tiedToNext = false) }), pasted)
        assertEquals(org.soscore.model.StemDirection.UP, (pasted as NoteEvent).stem)
    }
}
