package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.Duration
import org.soscore.model.NoteValue
import org.soscore.model.TimeSignature

/** Rests show the beats, as engravers write them, and lengths are written as few tied notes as they can be. */
class LengthsTest {
    private val q = NoteValue.QUARTER.ticks
    private val e = NoteValue.EIGHTH.ticks

    private fun rests(start: Int, end: Int, time: TimeSignature = TimeSignature.FOUR_FOUR): String =
        Lengths.rests(start, end, time)!!.joinToString(" ") { name(it) }

    private fun name(d: Duration) = "whqest"[d.value.ordinal] + ".".repeat(d.dots)

    @Test
    fun `in simple time, rests fill the beat, then beats, and a half rest starts on beat 1 or 3`() {
        assertEquals("e q h", rests(e, 4 * q))
        assertEquals("q h", rests(q, 4 * q))
        // Three beats are a half and a quarter, not a dotted half, which simple time avoids.
        assertEquals("h q", rests(0, 3 * q))
        // Beats 2 and 3 are two quarters: a half rest there would hide the middle of the measure.
        assertEquals("q q", rests(q, 3 * q))
        assertEquals("h", rests(0, 2 * q, TimeSignature(3, 4)))
        assertEquals("q q", rests(q, 3 * q, TimeSignature(3, 4)))
    }

    @Test
    fun `in compound time, a beat is a dotted quarter rest, and its eighths show its three parts`() {
        val sixEight = TimeSignature(6, 8)
        assertEquals("e e q.", rests(e, 6 * e, sixEight))
        assertEquals("q.", rests(0, 3 * e, sixEight))
        assertEquals("q", rests(0, 2 * e, sixEight))
        assertEquals("h.", rests(0, 6 * e, TimeSignature(12, 8)))
        assertEquals("q. q.", rests(3 * e, 9 * e, TimeSignature(12, 8)))
    }

    @Test
    fun `uneven time signatures rest by their groups`() {
        // 5/8 is three eighths and two; 7/8 is two, two and three.
        assertEquals("q. q", rests(0, 5 * e, TimeSignature(5, 8)))
        assertEquals("q q q.", rests(0, 7 * e, TimeSignature(7, 8)))
    }

    @Test
    fun `a length is written as few tied notes as it can be`() {
        assertEquals(listOf(Duration.HALF, Duration.EIGHTH), Lengths.tied(5 * e))
        assertEquals(listOf(Duration(NoteValue.HALF, 2)), Lengths.tied(7 * e))
        assertEquals(Duration(NoteValue.QUARTER, 1), Lengths.single(3 * e))
        assertEquals(null, Lengths.single(5 * e))
    }

    @Test
    fun `a tied note never leaves less than the shortest note to write`() {
        val t = NoteValue.THIRTY_SECOND.ticks
        // A sixteenth would leave a sixty-fourth, which soscore doesn't have.
        assertEquals(
            listOf(Duration(NoteValue.THIRTY_SECOND, 1), Duration(NoteValue.THIRTY_SECOND)),
            Lengths.tied(5 * t / 2),
        )
        // Every length in thirty-seconds up to two whole notes can be written, and adds up.
        for (n in 1..64) assertEquals(n * t, Lengths.tied(n * t)?.sumOf { it.ticks })
        // Less than the shortest note can't be.
        assertEquals(null, Lengths.tied(t / 2))
    }

    @Test
    fun `rests the rules can't finish give way to ones that can, and the rest stay as the rules have them`() {
        val t = NoteValue.THIRTY_SECOND.ticks
        val four = TimeSignature.FOUR_FOUR
        // A sixteenth rest would leave a sixty-fourth: a dotted thirty-second and a thirty-second instead.
        assertEquals(
            listOf(Duration(NoteValue.THIRTY_SECOND, 1), Duration(NoteValue.THIRTY_SECOND)),
            Lengths.rests(0, 5 * t / 2, four),
        )
        // After a quarter and five thirty-seconds, the rest of the measure is written too, and adds up.
        val start = NoteValue.QUARTER.ticks + 5 * t / 2
        assertEquals(four.measureTicks - start, Lengths.rests(start, four.measureTicks, four)?.sumOf { it.ticks })
        // Less than the shortest rest can't be written.
        assertEquals(null, Lengths.rests(0, t / 2, four))
    }
}
