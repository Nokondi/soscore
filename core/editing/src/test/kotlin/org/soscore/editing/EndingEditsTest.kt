package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Ending
import org.soscore.model.IdSource

class EndingEditsTest {
    private val n = Notation()

    @Test
    fun `a first ending goes on the selected measures, with an end repeat, and is removed again`() {
        val s = n.score("C5w", "D5w", "E5w", "F5w")
        val anchor = setOf(ElementRef.NoteRef(s.find("D5w").id, 0))
        val range = Ranges.extended(s, Ranges.extended(s, anchor, 0, 0)!!, 1, 0)!!
        val done = assertIs<EditResult.Done>(EndingEdits.ending(listOf(1)).apply(s, range, IdSource.counting()))
        assertEquals("Added a first ending, with an end repeat", done.done)
        val measures = done.score.parts[0].measures
        assertEquals(listOf(null, Ending(listOf(1)), Ending(listOf(1)), null), measures.map { it.ending })
        assertEquals(Barline.REPEAT_END, measures[2].endBarline)
        val ref = done.selection.single() as ElementRef.EndingRef
        assertEquals(measures[1].id, ref.measureId)
        val removed = assertIs<EditResult.Done>(MarkEdits.remove.apply(done.score, setOf(ref)))
        assertEquals("Removed the first ending", removed.done)
        assertEquals(List(4) { null }, removed.score.parts[0].measures.map { it.ending })
    }

    @Test
    fun `a second ending goes on the note's measure, and from the cursor's in Add mode, without a repeat`() {
        val s = n.score("C5w", "D5w", "E5w")
        val note = setOf(ElementRef.NoteRef(s.find("E5w").id, 0))
        val done = assertIs<EditResult.Done>(EndingEdits.ending(listOf(2)).apply(s, note, IdSource.counting()))
        assertEquals("Added a second ending", done.done)
        assertEquals(Barline.REGULAR, done.score.parts[0].measures[2].endBarline)
        val cursor = InputCursor(0, 0, 1, 0, 0)
        val added = assertIs<EditResult.Done>(EndingEdits.ending(listOf(1, 2), cursor).apply(s, emptySet()))
        assertEquals(Ending(listOf(1, 2)), added.score.parts[0].measures[1].ending)
    }
}
