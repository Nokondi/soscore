package org.soscore.model

import kotlin.test.Test
import kotlin.test.assertEquals

class SlursTest {
    private fun note(id: String, to: String? = null) =
        NoteEvent(ElementId(id), listOf(Note(Pitch(Step.C, 5))), Duration.QUARTER, slurTo = to?.let(::ElementId))

    private fun rest(id: String) = RestEvent(ElementId(id), Duration.QUARTER)

    private fun slur(from: String, to: String) = Slur(ElementId(from), ElementId(to))

    @Test
    fun `a slur runs from its note to a later note on the staff`() {
        val events = listOf(note("a", "c"), note("b"), note("c", "d"), note("d"))
        // One may start on the note another ends on.
        assertEquals(listOf(slur("a", "c"), slur("c", "d")), Slurs.of(events))
    }

    @Test
    fun `slurs nest but don't cross, and one to a rest, an earlier note or nowhere isn't there`() {
        val nested = listOf(note("a", "d"), note("b", "c"), note("c"), note("d"))
        assertEquals(listOf(slur("a", "d"), slur("b", "c")), Slurs.of(nested))
        val crossing = listOf(note("a", "c"), note("b", "d"), note("c"), note("d"))
        assertEquals(listOf(slur("a", "c")), Slurs.of(crossing))
        val broken = listOf(note("a", "r"), rest("r"), note("b", "a"), note("c", "gone"))
        assertEquals(emptyList(), Slurs.of(broken))
    }
}
