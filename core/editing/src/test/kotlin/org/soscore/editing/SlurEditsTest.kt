package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Slur
import org.soscore.model.Slurs
import org.soscore.model.Step

private const val CROSSING = "That would cross another slur. Slurs can go inside one another, but not cross."

class SlurEditsTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selected: Event? = null, ids: String = "new"): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, setOfNotNull(selected?.let(::ref)), IdSource.counting(ids)))

    private fun refused(edit: Edit, score: Score, selected: Event): String =
        assertIs<EditResult.Refused>(edit.apply(score, setOf(ref(selected)), IdSource.counting())).reason

    /** What S does to [selected]. */
    private fun s(score: Score, selected: Event) = SlurEdits.addOrExtend(score, setOf(ref(selected)))

    @Test
    fun `S slurs a note to the next, over rests, and again extends it, across a barline too`() {
        val s = n.score("C5q r:q D5q E5q", "F5w")
        val added = done(s(s, s.find("C5q")), s, s.find("C5q"))
        assertEquals(listOf("C5q( r:q D5q) E5q", "F5w"), added.score.staffText())
        assertEquals("Slurred to D 5", added.done)
        val c = added.score.find("C5q")
        val extended = done(s(added.score, c), added.score, c)
        assertEquals(listOf("C5q( r:q D5q E5q)", "F5w"), extended.score.staffText())
        assertEquals("Slur extended to E 5", extended.done)
        val again = done(s(extended.score, c), extended.score, c)
        assertEquals(listOf("C5q( r:q D5q E5q", "F5w)"), again.score.staffText())
        assertEquals(
            "There's no note after the slur's end to extend it to.",
            refused(SlurEdits.extend, again.score, c),
        )
    }

    @Test
    fun `Shift S shortens a slur a note at a time, then removes it`() {
        val s = n.score("C5q( D5q E5q) F5q")
        val shorter = done(SlurEdits.shorten, s, s.find("C5q"))
        assertEquals(listOf("C5q( D5q) E5q F5q"), shorter.score.staffText())
        assertEquals("Slur shortened to D 5", shorter.done)
        val gone = done(SlurEdits.shorten, shorter.score, s.find("C5q"))
        assertEquals(listOf("C5q D5q E5q F5q"), gone.score.staffText())
        assertEquals("Removed the slur", gone.done)
        assertNull((gone.score.find("C5q") as NoteEvent).slurTo)
    }

    @Test
    fun `slurs go inside one another, or start where one ends, but don't cross`() {
        val s = n.score("C5q( D5q E5q) F5q")
        assertEquals(
            listOf("C5q( D5q( E5q)) F5q"),
            done(s(s, s.find("D5q")), s, s.find("D5q")).score.staffText(),
        )
        assertEquals(listOf("C5q( D5q E5q)( F5q)"), done(s(s, s.find("E5q")), s, s.find("E5q")).score.staffText())
        val nested = n.score("C5q( D5q( E5q)) F5q")
        assertEquals(CROSSING, refused(SlurEdits.extend, nested, nested.find("D5q")))
    }

    @Test
    fun `a slur isn't extended or added over a range where it would lose another that it crosses`() {
        // C to D, then D to F: extending the first to E would cross the second, which would be lost.
        val s = n.score("C5q( D5q)( E5q F5q)")
        assertEquals(CROSSING, refused(SlurEdits.extend, s, s.find("C5q")))
        // D to G, from inside the range's measure to past it: a slur over the measure would cross it.
        val over = n.score("C5q D5q( E5q F5q", "G5w)")
        val range = Ranges.selection(over, Ranges.range(over, 0, 0, 0, 0))
        val refused = assertIs<EditResult.Refused>(SlurEdits.range.apply(over, range, IdSource.counting()))
        assertEquals(CROSSING, refused.reason)
    }

    @Test
    fun `S on a range slurs each staff from its first note to its last`() {
        val s = n.score("r:q C5q D5q E5q | C3h D3h", "F5w | R")
        val range = Ranges.selection(s, Ranges.range(s, 0, 1, 0, 1))
        val result = assertIs<EditResult.Done>(SlurEdits.range.apply(s, range, IdSource.counting()))
        assertEquals(listOf("r:q C5q( D5q E5q", "F5w)"), result.score.staffText())
        assertEquals(listOf("C3h( D3h)", "R"), result.score.staffText(staff = 1))
        assertEquals("Added 2 slurs", result.done)
    }

    @Test
    fun `a note offers to add a slur, and one starting a slur to extend, shorten or remove it`() {
        val s = n.score("C5q( D5q) E5q r:q")
        fun names(e: Event) = SlurEdits.available(s, setOf(ref(e))).map { it.name }
        assertEquals(listOf("Extend slur", "Shorten slur", "Remove slur"), names(s.find("C5q")))
        assertEquals(listOf("Add slur"), names(s.find("D5q")))
        assertEquals(emptyList(), names(s.find("E5q")), "no note after it to slur to")
        assertEquals(emptyList(), names(s.find("r:q")))
    }

    @Test
    fun `a slur whose end is made a rest goes, and doesn't come back if it's a note again`() {
        val session = EditSession(n.score("C5q( D5q) E5q F5q"))
        val d = session.score.find("D5q")
        session.select(setOf(ref(d)))
        session.perform(LengthEdits.toRest)
        assertNull((session.score.find("C5q") as NoteEvent).slurTo)
        session.perform(LengthEdits.toNote(Step.D))
        assertEquals(listOf("C5q D5q E5q F5q"), session.score.staffText())
        session.undo()
        session.undo()
        assertEquals(listOf("C5q( D5q) E5q F5q"), session.score.staffText(), "undo brings it back")
    }

    @Test
    fun `a slurred note split over a barline keeps its slur on its first part`() {
        val s = n.score("r:h C5h(", "D5w)")
        val longer = done(LengthEdits.value(NoteValue.WHOLE), s, s.find("C5h"))
        val c = s.find("C5h")
        val d = s.find("D5w")
        assertEquals(listOf(Slur(c.id, d.id)), Slurs.of(longer.score.parts[0], 0))
    }

    @Test
    fun `copied measures keep their slurs, between the copied notes`() {
        val s = n.score("C5q( D5q E5q) F5q", "R")
        val clip = checkNotNull(Clipboard.copy(s, Ranges.selection(s, Ranges.range(s, 0, 0, 0, 0))))
        val target = Ranges.selection(s, Ranges.range(s, 1, 1, 0, 0))
        val pasted = assertIs<EditResult.Done>(Clipboard.paste(clip).apply(s, target, IdSource.counting()))
        assertEquals(listOf("C5q( D5q E5q) F5q", "C5q( D5q E5q) F5q"), pasted.score.staffText())
    }

    @Test
    fun `in Add mode, notes entered while a slur is open end it, each further on`() {
        val s = n.score("C5q r:q r:h")
        val c = s.find("C5q")
        val entered = done(Entry.note(InputCursor(0, 0, 0, q, 4), Duration.QUARTER, Step.D, slurFrom = c.id), s)
        assertEquals(listOf("C5q( D5q) r:h"), entered.score.staffText())
        assertEquals("Entered, slurred", entered.done)
        val second = Entry.note(InputCursor(0, 0, 0, 2 * q, 4), Duration.QUARTER, Step.E, slurFrom = c.id)
        val next = done(second, entered.score, ids = "more")
        assertEquals(listOf("C5q( D5q E5q) r:q"), next.score.staffText())
    }
}
