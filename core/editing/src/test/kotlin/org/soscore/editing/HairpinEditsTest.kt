package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

class HairpinEditsTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>) =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting("h")))

    private fun key(crescendo: Boolean, score: Score, selection: Set<ElementRef>) =
        HairpinEdits.key(crescendo, score, selection)

    private fun hairpins(score: Score): List<Pair<Int, Direction>> = score.parts[0].measures.flatMapIndexed {
            m,
            measure,
        ->
        measure.directions.filter { it.content is DirectionContent.Hairpin }.map { m to it }
    }

    private fun Direction.hairpin() = content as DirectionContent.Hairpin

    @Test
    fun `less than adds a crescendo from the note to the next, and again lengthens it, across the barline too`() {
        val s = n.score("C5q r:q E5h", "F5w")
        val added = done(key(true, s, setOf(ref(s.find("C5q")))), s, setOf(ref(s.find("C5q"))))
        val (_, h) = hairpins(added.score).single()
        assertEquals(DirectionContent.Hairpin(true, q), h.content, "to the rest after it")
        assertEquals(setOf<ElementRef>(ElementRef.DirectionRef(h.id)), added.selection)
        var score = added.score
        val selected = added.selection
        repeat(2) { score = done(key(true, score, selected), score, selected).score }
        assertEquals(4 * q, hairpins(score).single().second.hairpin().length, "to F 5, in the next measure")
        val shorter = done(HairpinEdits.shorten, score, selected)
        assertEquals(2 * q, hairpins(shorter.score).single().second.hairpin().length)
    }

    @Test
    fun `greater than on a crescendo makes it a diminuendo, and it can't be shortened past the next note`() {
        val s = n.score("C5q D5q E5h")
        val c = setOf(ref(s.find("C5q")))
        val added = done(HairpinEdits.add(true), s, c)
        val changed = done(key(false, added.score, added.selection), added.score, added.selection)
        assertEquals(DirectionContent.Hairpin(false, q), hairpins(changed.score).single().second.content)
        assertEquals(
            HairpinEdits.SHORTEST,
            assertIs<EditResult.Refused>(HairpinEdits.shorten.apply(changed.score, added.selection)).reason,
        )
        val actions = HairpinEdits.available(changed.score, added.selection).map { it.name }
        assertEquals(listOf("Lengthen hairpin", "Shorten hairpin", "Change to crescendo hairpin"), actions)
    }

    @Test
    fun `on a range, a hairpin runs across its measures`() {
        val s = n.score("C5q D5q E5q F5q", "G5w", "A5w")
        val range = Ranges.extended(s, Ranges.extended(s, setOf(ref(s.find("D5q"))), 0, 0)!!, 1, 0)!!
        val done = done(key(false, s, range), s, range)
        assertEquals("Added a diminuendo hairpin", done.done)
        val (m, h) = hairpins(done.score).single()
        assertEquals(0 to 0, m to h.offset)
        assertEquals(8 * q, h.hairpin().length)
    }

    @Test
    fun `in Add mode, a hairpin runs from where the cursor was to where it is`() {
        val s = n.score("C5q D5q E5q F5q", "G5w")
        val from = InputCursor(0, 0, 0, q, 0)
        val to = InputCursor(0, 0, 1, 0, 0)
        val done = done(HairpinEdits.between(true, from, to), s, emptySet())
        assertEquals("Added crescendo hairpin, beat 2, measure 1, to the end of measure 1", done.done)
        assertEquals(3 * q, hairpins(done.score).single().second.hairpin().length)
        val back = HairpinEdits.between(true, to, from).apply(s, emptySet())
        assertIs<EditResult.Refused>(back)
    }
}
