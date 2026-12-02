package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Duration

class SnappingTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    @Test
    fun `the cursor can stop at each note's start, each step into a rest, and the end of the staff`() {
        val s = n.score("C5h r:h", "R")
        assertEquals(listOf(0, 2 * q, 3 * q), Cursors.positions(s, 0, 0, 0, Duration.QUARTER))
        assertEquals(listOf(0, 2 * q, 4 * q), Cursors.positions(s, 0, 0, 1, Duration.HALF))
    }

    @Test
    fun `a point on the page snaps to the nearest staff position and moment, and knows a note it's on`() {
        val s = n.score("C5h r:h", "R")
        val layout = ScoreLayouter().layout(s)
        val system = layout.pages[0].systems[0]
        val staff = system.staves[0]
        val measure = system.measures[0]

        // Over the half rest, on the top line.
        val onRest = Snapping.at(s, layout, 0, measure.positions.xAt(2 * q) + 0.5f, staff.yOf(8), Duration.QUARTER)!!
        assertEquals(InputCursor(0, 0, 0, 2 * q, 8), onRest.cursor)
        assertNull(onRest.note)

        // On the C 5's notehead, a step higher: the note to add a chord note to.
        val c5 = s.find("C5h")
        val head = layout.pages[0].hitTargets.first { it.ref == ElementRef.NoteRef(c5.id, 0) }.bounds
        val onNote = Snapping.at(s, layout, 0, (head.left + head.right) / 2, staff.yOf(6), Duration.QUARTER)!!
        assertEquals(InputCursor(0, 0, 0, 0, 6), onNote.cursor)
        assertEquals(c5.id, onNote.note)

        // Well above the music, in the title's space: nothing.
        assertNull(Snapping.at(s, layout, 0, measure.positions.xAt(0), staff.top - 20f, Duration.QUARTER))
    }
}
