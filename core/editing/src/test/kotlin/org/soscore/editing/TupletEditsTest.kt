package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class TupletEditsTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selected: Event? = null): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, setOfNotNull(selected?.let(::ref)), IdSource.counting()))

    private fun refused(edit: Edit, score: Score, selected: Event? = null): String = assertIs<EditResult.Refused>(
        edit.apply(score, setOfNotNull(selected?.let(::ref)), IdSource.counting()),
    ).reason

    private fun at(measure: Int, tick: Int) = InputCursor(0, 0, measure, tick, 4)

    @Test
    fun `a quarter made a triplet becomes three triplet eighths in its time, the first keeping its pitch`() {
        val s = n.score("C5q r:q r:h")
        val made = done(TupletEdits.toggle(3), s, s.find("C5q"))
        assertEquals(listOf("C5e^3e r:e^3e r:e^3e r:q r:h"), made.score.staffText())
        assertEquals("Made a triplet of eighths", made.done)
        // The same key on a note of it removes it: the first note, as long as the whole.
        val first = made.score.parts[0].measures[0].staves[0].events.first()
        val removed = done(TupletEdits.toggle(3), made.score, first)
        assertEquals(listOf("C5q r:q r:h"), removed.score.staffText())
        assertEquals("Removed the triplet. It's one quarter note now", removed.done)
    }

    @Test
    fun `duplets and quadruplets divide a dotted length, quintuplets and sextuplets a plain one`() {
        val compound = n.score("C5q. r:q.", time = TimeSignature(6, 8))
        assertEquals(
            listOf("C5e^2e r:e^2e r:q."),
            done(TupletEdits.toggle(2), compound, compound.find("C5q.")).score.staffText(),
        )
        assertEquals(
            listOf("C5e^4e r:e^4e r:e^4e r:e^4e r:q."),
            done(TupletEdits.toggle(4), compound, compound.find("C5q.")).score.staffText(),
        )
        val simple = n.score("C5q r:q r:h")
        assertEquals(
            listOf("C5s^5s r:s^5s r:s^5s r:s^5s r:s^5s r:q r:h"),
            done(TupletEdits.toggle(5), simple, simple.find("C5q")).score.staffText(),
        )
        // A measure rest can be made one, of the measure's length.
        val empty = n.score("R", time = TimeSignature(2, 4))
        assertEquals(
            listOf("r:q^3q r:q^3q r:q^3q"),
            done(TupletEdits.toggle(3), empty, empty.find("R")).score.staffText(),
        )
    }

    @Test
    fun `a tuplet that doesn't fit the length says why, and what would`() {
        val s = n.score("C5q. D5e C5t r:t r:s r:q E5q")
        assertEquals(
            "A triplet divides a note without a dot. For a dotted quarter, use a duplet, Control 2, or a " +
                "quadruplet, Control 4.",
            refused(TupletEdits.toggle(3), s, s.find("C5q.")),
        )
        assertEquals(
            "A duplet divides a dotted note. For an eighth, use a triplet, Control 3, a quintuplet, Control 5, or a " +
                "sextuplet, Control 6.",
            refused(TupletEdits.toggle(2), s, s.find("D5e")),
        )
        assertEquals(
            "A triplet of a thirty-second would need notes shorter than a thirty-second, which SOScore doesn't have.",
            refused(TupletEdits.toggle(3), s, s.find("C5t")),
        )
        val triplet = n.score("C5e^3e D5e^3e E5e^3e r:q r:h")
        assertEquals(
            "It's in a triplet already. Remove that first, with Control 3.",
            refused(TupletEdits.toggle(5), triplet, triplet.find("D5e^3e")),
        )
    }

    @Test
    fun `lengths change within a tuplet, taking its rests or leaving them, and stay in it`() {
        val s = n.score("C5e^3e r:e^3e r:e^3e r:q r:h")
        val longer = done(LengthEdits.value(NoteValue.QUARTER), s, s.find("C5e^3e"))
        assertEquals(listOf("C5q^3e r:e^3e r:q r:h"), longer.score.staffText())
        assertEquals("Changed to a triplet quarter note", longer.done)
        val shorter = done(LengthEdits.value(NoteValue.SIXTEENTH), s, s.find("C5e^3e"))
        assertEquals(listOf("C5s^3e r:s^3e r:e^3e r:e^3e r:q r:h"), shorter.score.staffText())
        // With no rests after it in the tuplet, there's no room: the notes after the tuplet aren't touched.
        val full = n.score("C5e^3e D5e^3e E5e^3e r:q r:h")
        assertEquals(
            "There isn't room for that in the triplet.",
            refused(LengthEdits.value(NoteValue.QUARTER), full, full.find("C5e^3e")),
        )
        // A tuplet's rest made a note keeps its length.
        val note = done(LengthEdits.toNote(Step.D), s, s.find("r:e^3e"))
        assertEquals(listOf("C5e^3e D5e^3e r:e^3e r:q r:h"), note.score.staffText())
    }

    @Test
    fun `in Add mode, a triplet is entered at the cursor, and notes go into it at the length picked`() {
        val s = n.score("R")
        val entered = done(TupletEdits.enter(at(0, 0), Duration.QUARTER, 3), s)
        assertEquals(listOf("r:e^3e r:e^3e r:e^3e r:q r:h"), entered.score.staffText())
        assertEquals(at(0, 0), entered.cursor, "the cursor stays at its start, to enter its notes")
        assertEquals("Entered a triplet of eighths", entered.done)
        // Through its rests a triplet eighth at a time.
        assertEquals(at(0, q / 3), Cursors.next(entered.score, at(0, 0), Duration.EIGHTH))
        var score = entered.score
        var cursor = at(0, 0)
        for (step in listOf(Step.C, Step.D, Step.E)) {
            val note = done(Entry.note(cursor, Duration.EIGHTH, step), score)
            score = note.score
            cursor = checkNotNull(note.cursor)
        }
        assertEquals(listOf("C5e^3e D5e^3e E5e^3e r:q r:h"), score.staffText())
        assertEquals(0 to q, cursor.measure to cursor.tick, "past the triplet")
        // A note longer than the room left is refused; one entered where a triplet starts with a note goes before it.
        assertEquals(
            "There isn't room for that in the triplet.",
            refused(Entry.note(at(0, q / 3), Duration.QUARTER, Step.F), n.score("C5e^3e r:e^3e D5e^3e r:q r:h")),
        )
        val before = done(Entry.note(at(0, 0), Duration.QUARTER, Step.G), score)
        assertEquals(listOf("G4q C5e^3e D5e^3e E5e^3e r:q r:q"), before.score.staffText())
        // A tuplet inside another isn't made.
        assertEquals(
            "That's in a triplet already, and tuplets can't go inside one another yet.",
            refused(TupletEdits.enter(at(0, q / 3), Duration.EIGHTH, 3), entered.score),
        )
    }

    @Test
    fun `entered on a note inside a tuplet, a note or rest takes its place, and the note is named`() {
        val s = n.score("C5e^3e D5e^3e E5e^3e r:q r:h")
        val same = done(Entry.note(at(0, q / 3), Duration.EIGHTH, Step.G), s)
        assertEquals(listOf("C5e^3e G4e^3e E5e^3e r:q r:h"), same.score.staffText())
        assertEquals("Entered in place of D 5", same.done)
        assertEquals(0 to 2 * q / 3, checkNotNull(same.cursor).let { it.measure to it.tick }, "on to the next note")
        // Shorter, it leaves a tuplet rest; a rest takes its place too.
        val shorter = done(Entry.note(at(0, q / 3), Duration.SIXTEENTH, Step.G), s)
        assertEquals(listOf("C5e^3e G4s^3e r:s^3e E5e^3e r:q r:h"), shorter.score.staffText())
        val rest = done(Entry.rest(at(0, q / 3), Duration.EIGHTH), s)
        assertEquals(listOf("C5e^3e r:e^3e E5e^3e r:q r:h"), rest.score.staffText())
        assertEquals("Entered in place of D 5", rest.done)
        // Longer takes the tuplet's rests after it, but never its notes.
        val roomy = n.score("C5e^3e D5e^3e r:e^3e r:q r:h")
        assertEquals(
            listOf("C5e^3e G4q^3e r:q r:h"),
            done(Entry.note(at(0, q / 3), Duration.QUARTER, Step.G), roomy).score.staffText(),
        )
        assertEquals(
            "There isn't room for that in the triplet.",
            refused(Entry.note(at(0, q / 3), Duration.QUARTER, Step.G), s),
        )
        // At the tuplet's start, as on any note, it goes before it.
        assertEquals(
            listOf("G4q C5e^3e D5e^3e E5e^3e r:q r:q"),
            done(Entry.note(at(0, 0), Duration.QUARTER, Step.G), s).score.staffText(),
        )
    }

    @Test
    fun `music moving along carries a tuplet whole, and won't push one across a barline`() {
        val s = n.score("C5q D5e^3e E5e^3e F5e^3e r:h")
        val moved = done(LengthEdits.value(NoteValue.HALF), s, s.find("C5q"))
        assertEquals(listOf("C5h D5e^3e E5e^3e F5e^3e r:q"), moved.score.staffText())
        // A quarter more takes a triplet ending a measure whole into the next; an eighth more would split it.
        val full = n.score("C5q D5q E5q F5e^3e G5e^3e A5e^3e", "B5w")
        assertEquals(
            listOf("C5h D5q E5q", "F5e^3e G5e^3e A5e^3e B5h.~", "B5q r:q r:h"),
            done(LengthEdits.value(NoteValue.HALF), full, full.find("C5q")).score.staffText(),
        )
        assertEquals(
            "That would put a triplet across a barline, and it has to stay in its measure.",
            refused(LengthEdits.addDot, full, full.find("C5q")),
        )
    }

    @Test
    fun `notes swap within a tuplet, but not across its edge`() {
        val s = n.score("C5q D5e^3e E5q^3e r:h")
        assertEquals(
            listOf("C5q E5q^3e D5e^3e r:h"),
            done(MoveEdits.swapNext, s, s.find("D5e^3e")).score.staffText(),
        )
        assertEquals(
            "It can't swap places across the edge of a triplet.",
            refused(MoveEdits.swapNext, s, s.find("C5q")),
        )
    }

    @Test
    fun `a note offers to be made the tuplets its length can hold, and one in a tuplet to remove it`() {
        val s = n.score("C5q D5q. E5e^3e F5e^3e G5e^3e r:e")
        fun names(e: Event) = TupletEdits.available(s, setOf(ref(e))).map { it.name }
        assertEquals(listOf("Make triplet", "Make quintuplet", "Make sextuplet"), names(s.find("C5q")))
        assertEquals(listOf("Make duplet", "Make quadruplet"), names(s.find("D5q.")))
        assertEquals(listOf("Remove triplet"), names(s.find("E5e^3e")))
        // The key's edit is named for what it does, so undo says which: "Undo remove triplet".
        val inTriplet = setOf(ref(s.find("E5e^3e")))
        assertEquals("Remove triplet", TupletEdits.toggle(3, s, inTriplet).name)
        assertEquals("Make quintuplet", TupletEdits.toggle(5, s, setOf(ref(s.find("C5q")))).name)
        assertEquals("Remove triplet", TupletEdits.tripletOrRemove(s, inTriplet).name)
        assertEquals("Make triplet", TupletEdits.tripletOrRemove(s, setOf(ref(s.find("C5q")))).name)
    }
}
