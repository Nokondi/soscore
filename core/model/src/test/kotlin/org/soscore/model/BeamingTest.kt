package org.soscore.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BeamingTest {
    private var n = 0
    private fun note(value: NoteValue, dots: Int = 0) =
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(Step.C, 5))), Duration(value, dots))
    private fun rest(value: NoteValue) = RestEvent(ElementId("r${n++}"), Duration(value))
    private val e = NoteValue.EIGHTH
    private val s = NoteValue.SIXTEENTH
    private fun eighths(count: Int) = List(count) { note(e) }

    @Test
    fun `eighths in 4 4 are beamed in half measures`() {
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4, 5, 6, 7)), Beaming.groups(eighths(8), TimeSignature(4, 4)))
        assertEquals(
            listOf(listOf(0, 1, 2, 3)),
            Beaming.groups(eighths(8), TimeSignature(4, 4, TimeSymbol.COMMON)).take(1),
        )
    }

    @Test
    fun `eighths in 3 4 and 2 4 are beamed by the beat`() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5)), Beaming.groups(eighths(6), TimeSignature(3, 4)))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), Beaming.groups(eighths(4), TimeSignature(2, 4)))
    }

    @Test
    fun `compound and irregular eighth meters group in threes and twos`() {
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4, 5)), Beaming.groups(eighths(6), TimeSignature(6, 8)))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4)), Beaming.groups(eighths(5), TimeSignature(5, 8)))
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4, 5, 6)),
            Beaming.groups(eighths(7), TimeSignature(7, 8)),
        )
        assertEquals(listOf(listOf(0, 1, 2, 3)), Beaming.groups(eighths(4), TimeSignature(2, 2)), "a half-note beat")
    }

    @Test
    fun `rests, longer notes and beat boundaries break beams`() {
        val withRest = listOf(note(e), rest(e), note(e), note(e))
        assertEquals(listOf(listOf(2, 3)), Beaming.groups(withRest, TimeSignature(2, 4)))
        val withQuarter = listOf(note(NoteValue.QUARTER), note(e), note(e))
        assertEquals(listOf(listOf(1, 2)), Beaming.groups(withQuarter, TimeSignature(2, 4)))
        // An eighth that starts off the beat and is followed by a quarter isn't beamed to anything.
        val syncopated = listOf(note(e), note(NoteValue.QUARTER), note(e))
        assertEquals(emptyList(), Beaming.groups(syncopated, TimeSignature(2, 4)))
        // A dotted eighth and sixteenth fill a beat and are beamed; four sixteenths in 4/4 stay within their beat.
        val dotted = listOf(note(e, dots = 1), note(s)) + List(4) { note(s) }
        assertEquals(listOf(listOf(0, 1), listOf(2, 3, 4, 5)), Beaming.groups(dotted, TimeSignature(2, 4)))
    }

    @Test
    fun `a pickup is grouped from the end of the measure`() {
        // Three eighths before beat 1 in 2/4: the first is off the beat on its own, the last two share beat 2.
        assertEquals(listOf(listOf(1, 2)), Beaming.groups(eighths(3), TimeSignature(2, 4), pickup = true))
    }

    @Test
    fun `beat groups are worked out, not listed, so any number of beats is cheap`() {
        val most = TimeSignature(TimeSignature.MAX_BEATS, 4)
        assertEquals(listOf(listOf(0, 1)), Beaming.groups(eighths(2), most))
        assertEquals(listOf(listOf(0, 1)), Beaming.groups(eighths(2), most, pickup = true))
        assertEquals(listOf(listOf(0, 1, 2)), Beaming.groups(eighths(3), TimeSignature(TimeSignature.MAX_BEATS, 8)))
        // Past the end of an overfull 5/8 measure, groups go on in twos, like its last group.
        assertEquals(
            listOf(listOf(0, 1, 2), listOf(3, 4), listOf(5, 6), listOf(7, 8)),
            Beaming.groups(eighths(9), TimeSignature(5, 8)),
        )
        assertFailsWith<IllegalArgumentException> { TimeSignature(TimeSignature.MAX_BEATS + 1, 4) }
    }

    @Test
    fun `sixteenths get a second beam, with hooks where a note has no neighbour to share it`() {
        val dottedRhythm = listOf(note(e, dots = 1), note(s))
        assertEquals(
            listOf(listOf(BeamType.BEGIN), listOf(BeamType.END, BeamType.BACKWARD_HOOK)),
            Beaming.beams(dottedRhythm),
        )
        val sixteenthFirst = listOf(note(s), note(e, dots = 1))
        assertEquals(
            listOf(listOf(BeamType.BEGIN, BeamType.FORWARD_HOOK), listOf(BeamType.END)),
            Beaming.beams(sixteenthFirst),
        )
        val run = listOf(note(e), note(s), note(s))
        assertEquals(
            listOf(
                listOf(BeamType.BEGIN),
                listOf(BeamType.CONTINUE, BeamType.BEGIN),
                listOf(BeamType.END, BeamType.END),
            ),
            Beaming.beams(run),
        )
        assertEquals(3, Beaming.beams(listOf(note(NoteValue.THIRTY_SECOND), note(NoteValue.THIRTY_SECOND)))[0].size)
    }
}
