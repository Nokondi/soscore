package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.Step

class EntryTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    /** The cursor on the top staff, [tick] ticks into [measure], on the middle line (B 4 in the treble clef). */
    private fun at(measure: Int, tick: Int, step: Int = 4) = InputCursor(0, 0, measure, tick, step)

    private fun done(edit: Edit, score: Score): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, emptySet(), IdSource.counting()))

    @Test
    fun `the cursor steps through rests by the note length, and over notes to their end`() {
        val s = n.score("C5h r:h", "R")
        var c = at(0, 0)
        val stops = mutableListOf<Pair<Int, Int>>()
        while (true) {
            stops += c.measure to c.tick
            c = Cursors.next(s, c, Duration.QUARTER) ?: break
        }
        // Over the half note, through the rests a quarter at a time, then to the end of the staff.
        assertEquals(
            listOf(0 to 0, 0 to 2 * q, 0 to 3 * q, 1 to 0, 1 to q, 1 to 2 * q, 1 to 3 * q, 1 to 4 * q),
            stops,
        )
        assertEquals(at(0, 3 * q), Cursors.previous(s, at(1, 0), Duration.QUARTER))
        assertEquals(at(0, 0), Cursors.previous(s, at(0, 2 * q), Duration.QUARTER))
        assertNull(Cursors.previous(s, at(0, 0), Duration.QUARTER))
    }

    @Test
    fun `the cursor's position is said in words, with what entering there would do`() {
        val s = n.score("C5h r:h", "R")
        assertEquals("B 4, beat 1, measure 1, on C 5, half note", Cursors.describe(s, at(0, 0)))
        assertEquals("B 4, beat 3, measure 1, on a half rest", Cursors.describe(s, at(0, 2 * q)))
        assertEquals("B 4, beat 4, measure 1, in a half rest", Cursors.describe(s, at(0, 3 * q)))
        assertEquals("B 4, beat 1, measure 2, on a measure rest", Cursors.describe(s, at(1, 0)))
        assertEquals("B 4, end of the staff, after measure 2", Cursors.describe(s, at(1, 4 * q)))
    }

    @Test
    fun `the cursor's pitch takes the key signature, and an earlier accidental in the measure`() {
        val d = n.score("C5q r:q r:h", key = KeySignature(2))
        // The bottom space of the treble staff is F: F sharp in D major.
        assertEquals(Pitch(Step.F, 4, Pitch.SHARP), Cursors.pitch(d, at(0, q, step = 1)))
        val natural = n.score("F4q r:q r:h", key = KeySignature(2))
        assertEquals(Pitch(Step.F, 4), Cursors.pitch(natural, at(0, q, step = 1)))
    }

    @Test
    fun `a note entered on a rest takes its time, and the cursor moves on`() {
        val s = n.score("C5q r:q r:h")
        val result = done(Entry.note(at(0, q), Duration.QUARTER, Step.E), s)
        // E nearest the C 5 before it is E 5.
        assertEquals(listOf("C5q E5q r:h"), result.score.staffText())
        assertEquals(at(0, 2 * q, step = 7), result.cursor)
        assertEquals("Entered", result.done)
        val entered = result.score.find("E5q")
        assertEquals(setOf<ElementRef>(ElementRef.NoteRef(entered.id, 0)), result.selection)
    }

    @Test
    fun `a longer note takes the rests after the one it's entered on`() {
        val s = n.score("C5q r:q r:h")
        assertEquals(listOf("C5q E5h r:q"), done(Entry.note(at(0, q), Duration.HALF, Step.E), s).score.staffText())
    }

    @Test
    fun `a note entered inside a rest leaves the rest before it`() {
        val s = n.score("R")
        // C nearest the cursor's B 4 is C 5.
        assertEquals(listOf("r:q C5q r:h"), done(Entry.note(at(0, q), Duration.QUARTER, Step.C), s).score.staffText())
    }

    @Test
    fun `a note entered on a note goes before it, and the music after moves along`() {
        val s = n.score("C5q D5q E5q F5q")
        // G nearest the C 5 before it is G 4, three steps down.
        val result = done(Entry.note(at(0, q), Duration.QUARTER, Step.G), s)
        assertEquals(listOf("C5q G4q D5q E5q", "F5q r:q r:h"), result.score.staffText())
        assertEquals(
            "Entered. Later notes on this staff moved along by a quarter. 1 measure added at the end",
            result.done,
        )
    }

    @Test
    fun `at the end of the staff, entering adds a measure`() {
        val s = n.score("C5w")
        val result = done(Entry.note(at(0, 4 * q), Duration.QUARTER, Step.D), s)
        assertEquals(listOf("C5w", "D5q r:q r:h"), result.score.staffText())
        assertEquals(at(1, q, step = 6), result.cursor)
    }

    @Test
    fun `enter places a note at the cursor's pitch, and rests can be entered too`() {
        val s = n.score("R")
        assertEquals(listOf("B4q r:q r:h"), done(Entry.note(at(0, 0), Duration.QUARTER), s).score.staffText())
        val rest = done(Entry.rest(at(0, 0), Duration.EIGHTH), n.score("C5w"))
        assertEquals(listOf("r:e C5h..~", "C5e r:e r:q r:h"), rest.score.staffText())
    }

    @Test
    fun `a letter with shift adds the note above to the chord just entered`() {
        val s = n.score("C5q r:q r:h")
        val result = done(Entry.addToChord(at(0, q), Step.E), s)
        assertEquals(listOf("C5+E5q r:q r:h"), result.score.staffText())
        val again = done(Entry.addToChord(at(0, q), Step.C), result.score)
        assertEquals(listOf("C5+E5+C6q r:q r:h"), again.score.staffText())
        val none = assertIs<EditResult.Refused>(Entry.addToChord(at(0, 0), Step.E).apply(s, emptySet()))
        assertEquals("There's no note just before the cursor to add to.", none.reason)
    }

    @Test
    fun `undoing an entry puts the cursor back`() {
        val session = EditSession(n.score("R"), ids = IdSource.counting())
        session.moveCursor(at(0, 0))
        session.perform(Entry.note(at(0, 0), Duration.QUARTER, Step.C))
        assertEquals(at(0, q, step = 5), session.cursor)
        session.undo()
        assertEquals(at(0, 0), session.cursor)
        session.redo()
        assertEquals(at(0, q, step = 5), session.cursor)
    }

    @Test
    fun `moving to another staff puts the cursor on its middle line`() {
        val s = Notation().score("C5w | C3w")
        val low = InputCursor.START.copy(step = -2)
        assertEquals(InputCursor(0, 1, 0, 0, MIDDLE_LINE), Cursors.otherStaff(s, low, 1))
        assertEquals(null, Cursors.otherStaff(s, low, -1))
    }

    @Test
    fun `a chord note above the highest octave is refused, as other edits refuse it`() {
        val s = n.score("B9q r:q r:h")
        val after = at(0, NoteValue.QUARTER.ticks)
        val refused = assertIs<EditResult.Refused>(Entry.addToChord(after, Step.C).apply(s, emptySet()))
        assertEquals("B 9 is as high as notes go.", refused.reason)
        // Below the top it still goes in.
        val chord = done(Entry.addToChord(after, Step.G), n.score("B8q r:q r:h"))
        assertEquals(listOf("B8+G9q r:q r:h"), chord.score.staffText())
    }

    @Test
    fun `a note or rest entered between tied notes breaks the tie, across a barline too`() {
        val half = NoteValue.HALF.ticks
        val tied = n.score("C5h~ C5h", "R")
        val d = done(Entry.note(at(0, half), Duration.QUARTER, Step.D), tied)
        assertEquals("C5h", d.score.staffText().first().split(" ").first())
        val rest = done(Entry.rest(at(0, half), Duration.QUARTER), tied)
        assertEquals("C5h", rest.score.staffText().first().split(" ").first())
        val over = n.score("C5w~", "C5w")
        val across = done(Entry.note(at(1, 0), Duration.QUARTER, Step.D), over)
        assertEquals("C5w", across.score.staffText().first())
        // The same pitch keeps it.
        val same = done(Entry.note(at(0, half), Duration.QUARTER, Step.C), tied)
        assertEquals("C5h~", same.score.staffText().first().split(" ").first())
    }
}
