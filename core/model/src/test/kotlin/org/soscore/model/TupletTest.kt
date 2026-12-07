package org.soscore.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TupletTest {
    private var n = 0
    private fun note(d: Duration) = NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(Step.C, 5))), d)
    private fun rest(d: Duration) = RestEvent(ElementId("r${n++}"), d)
    private val triplet = Tuplet.triplet(NoteValue.EIGHTH)
    private val tripletEighth = Duration(NoteValue.EIGHTH, tuplet = triplet)

    @Test
    fun `a tuplet's notes last their written length fitted to it`() {
        assertEquals(320, tripletEighth.ticks)
        assertEquals(480, tripletEighth.writtenTicks)
        assertEquals(640, Duration(NoteValue.QUARTER, tuplet = triplet).ticks)
        assertEquals(960, triplet.ticks)
        // Quintuplet sixteenths fill a quarter; a duplet of eighths fills a dotted quarter.
        assertEquals(192, Duration(NoteValue.SIXTEENTH, tuplet = Tuplet(5, 4, NoteValue.SIXTEENTH)).ticks)
        assertEquals(720, Duration(NoteValue.EIGHTH, tuplet = Tuplet(2, 3, NoteValue.EIGHTH)).ticks)
        // A dotted triplet eighth, and the shortest: a triplet thirty-second.
        assertEquals(480, Duration(NoteValue.EIGHTH, dots = 1, tuplet = triplet).ticks)
        assertEquals(80, Duration(NoteValue.THIRTY_SECOND, tuplet = triplet).ticks)
        assertEquals(Duration.EIGHTH, tripletEighth.plain)
    }

    @Test
    fun `tuplets that don't come to whole ticks, such as septuplets, can't be made`() {
        assertFailsWith<IllegalArgumentException> {
            Duration(NoteValue.SIXTEENTH, tuplet = Tuplet(7, 4, NoteValue.SIXTEENTH))
        }
        assertFailsWith<IllegalArgumentException> { Tuplet(3, 3, NoteValue.EIGHTH) }
        assertFailsWith<IllegalArgumentException> { Tuplet(1, 2, NoteValue.EIGHTH) }
    }

    @Test
    fun `groups are runs of one tuplet, closed when they fill it`() {
        val quarterTriplet = Duration(NoteValue.QUARTER, tuplet = triplet)
        val events = listOf(
            note(Duration.QUARTER),
            note(tripletEighth),
            rest(tripletEighth),
            note(tripletEighth),
            note(quarterTriplet),
            note(tripletEighth),
            note(tripletEighth),
        )
        assertEquals(listOf(1..3, 4..5, 6..6), Tuplets.groups(events))
        // A different tuplet or a plain note closes a group early.
        val quintuplet = Duration(NoteValue.SIXTEENTH, tuplet = Tuplet(5, 4, NoteValue.SIXTEENTH))
        val mixed = listOf(note(tripletEighth), note(quintuplet), note(quintuplet), note(Duration.EIGHTH))
        assertEquals(listOf(0..0, 1..2), Tuplets.groups(mixed))
        assertEquals(emptyList(), Tuplets.groups(listOf(note(Duration.QUARTER))))
    }

    @Test
    fun `a tuplet's notes are beamed together, and apart from the notes around them`() {
        // Off the beat in 2/4: an eighth, a triplet of eighths across beat 2, an eighth.
        val events = listOf(note(Duration.EIGHTH)) + List(3) { note(tripletEighth) } + note(Duration.EIGHTH)
        assertEquals(listOf(listOf(1, 2, 3)), Beaming.groups(events, TimeSignature(2, 4)))
        // Two triplets in one beat of sixteenths are two groups.
        val sixteenths = Duration(NoteValue.SIXTEENTH, tuplet = Tuplet.triplet(NoteValue.SIXTEENTH))
        assertEquals(
            listOf(listOf(0, 1, 2), listOf(3, 4, 5)),
            Beaming.groups(List(6) { note(sixteenths) }, TimeSignature(2, 4)),
        )
    }
}
