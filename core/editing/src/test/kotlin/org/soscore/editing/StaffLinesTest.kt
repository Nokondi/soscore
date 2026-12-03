package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import org.soscore.layout.ElementRef
import org.soscore.model.IdSource

class StaffLinesTest {
    private val n = Notation()

    @Test
    fun `a score's lines are worked out once, and again for a changed score`() {
        val s = n.score("C5q D5q E5q F5q", "G5w")
        val lines = s.staffLines()
        // Asked again, as each symbol's edits are checked, the same lines come back without running through the score.
        assertSame(lines, s.staffLines())
        val changed = (
            MoveEdits.swapNext.apply(s, setOf(ElementRef.NoteRef(s.find("C5q").id, 0)), IdSource.counting())
                as EditResult.Done
            ).score
        assertNotSame(lines, changed.staffLines())
        assertEquals(listOf("D5q C5q E5q F5q", "G5w"), changed.staffText())
    }

    @Test
    fun `an event is found by its position along its line`() {
        val s = n.score("C5q D5q E5q F5q", "G5w")
        val line = s.staffLines().single()
        assertEquals(1, line.indexOf(s.find("D5q").id))
        assertEquals(4, line.indexOf(s.find("G5w").id))
        assertEquals(-1, line.indexOf(org.soscore.model.ElementId("none")))
    }
}
