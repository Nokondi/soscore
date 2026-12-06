package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

class ArticulationEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun toggle(mark: Articulation, score: Score, vararg selected: Event): EditResult {
        val selection = selected.map(::ref).toSet()
        return ArticulationEdits.toggle(mark, score, selection).apply(score, selection, IdSource.counting())
    }

    private fun marks(score: Score, id: Event): Set<Articulation> =
        score.parts[0].measures.flatMap { m -> m.staves.flatMap { it.events } }.single { it.id == id.id }.articulations

    @Test
    fun `an articulation goes on a note, and comes off again`() {
        val s = n.score("C5q D5q E5q F5q")
        val c = s.find("C5q")
        val added = assertIs<EditResult.Done>(toggle(Articulation.STACCATO, s, c))
        assertEquals(setOf(Articulation.STACCATO), marks(added.score, c))
        assertEquals("Added staccato", added.done)
        assertEquals(setOf(Articulation.STACCATO), ArticulationEdits.on(added.score, setOf(ref(c))))
        val removed = assertIs<EditResult.Done>(toggle(Articulation.STACCATO, added.score, c))
        assertEquals(emptySet(), marks(removed.score, c))
        assertEquals("Removed staccato", removed.done)
    }

    @Test
    fun `staccatissimo replaces staccato, and marcato an accent, but a tenuto goes with either`() {
        val s = n.score("C5q D5q E5q F5q")
        val c = s.find("C5q")
        var score = assertIs<EditResult.Done>(toggle(Articulation.STACCATO, s, c)).score
        score = assertIs<EditResult.Done>(toggle(Articulation.ACCENT, score, c)).score
        score = assertIs<EditResult.Done>(toggle(Articulation.TENUTO, score, c)).score
        score = assertIs<EditResult.Done>(toggle(Articulation.STACCATISSIMO, score, c)).score
        score = assertIs<EditResult.Done>(toggle(Articulation.MARCATO, score, c)).score
        assertEquals(setOf(Articulation.STACCATISSIMO, Articulation.TENUTO, Articulation.MARCATO), marks(score, c))
    }

    @Test
    fun `a rest takes a fermata, but no articulation`() {
        val s = n.score("C5q r:q E5q F5q")
        val rest = s.find("r:q")
        val held = assertIs<EditResult.Done>(toggle(Articulation.FERMATA, s, rest))
        assertEquals(setOf(Articulation.FERMATA), marks(held.score, rest))
        assertEquals(
            "Rests can't have a staccato, only a fermata. Select a note.",
            assertIs<EditResult.Refused>(toggle(Articulation.STACCATO, s, rest)).reason,
        )
    }

    @Test
    fun `on several notes, it goes on those without it, and comes off only once all have it`() {
        val s = n.score("C5q D5q r:q F5q")
        val (c, d, rest) = listOf(s.find("C5q"), s.find("D5q"), s.find("r:q"))
        val one = assertIs<EditResult.Done>(toggle(Articulation.ACCENT, s, c)).score
        val all = assertIs<EditResult.Done>(toggle(Articulation.ACCENT, one, c, d, rest))
        assertEquals("Added accent to 1 note", all.done)
        assertEquals(setOf(Articulation.ACCENT), marks(all.score, d))
        assertEquals(emptySet(), marks(all.score, rest), "a rest can't have an accent")
        val off = assertIs<EditResult.Done>(toggle(Articulation.ACCENT, all.score, c, d, rest))
        assertEquals("Removed accent from 2 notes", off.done)
    }

    @Test
    fun `in a range, it goes on every note`() {
        val s = n.score("C5q D5q E5q F5q", "G5h A5h")
        // From a note, its measure; then on to the next.
        val range = Ranges.extended(s, Ranges.extended(s, setOf(ref(s.find("C5q"))), 0, 0)!!, 1, 0)!!
        val edit = ArticulationEdits.toggle(Articulation.TENUTO, s, range)
        val done = assertIs<EditResult.Done>(edit.apply(s, range, IdSource.counting()))
        assertEquals("Added tenuto to 6 notes", done.done)
        assertEquals(setOf(Articulation.TENUTO), marks(done.score, s.find("A5h")))
    }

    @Test
    fun `a note split over a barline keeps an accent on its first part, and a staccato on its last`() {
        val s = n.score("C5h D5h", "R")
        var score = assertIs<EditResult.Done>(toggle(Articulation.ACCENT, s, s.find("D5h"))).score
        score = assertIs<EditResult.Done>(toggle(Articulation.STACCATO, score, s.find("D5h"))).score
        val d = score.find("D5h")
        val longer = assertIs<EditResult.Done>(LengthEdits.longer.apply(score, setOf(ref(d)), IdSource.counting()))
        assertEquals("C5h D5h~", longer.score.staffText().first())
        val (first, last) = longer.score.parts[0].measures.map { m ->
            m.staves[0].events.first { Notation.text(it).startsWith("D5") }
        }
        assertEquals(setOf(Articulation.ACCENT), first.articulations)
        assertEquals(setOf(Articulation.STACCATO), last.articulations)
    }

    @Test
    fun `the one selected note's marks can be taken off as actions`() {
        val s = n.score("C5q D5q E5q F5q")
        val c = s.find("C5q")
        val score = assertIs<EditResult.Done>(toggle(Articulation.FERMATA, s, c)).score
        assertEquals(listOf("Remove fermata"), ArticulationEdits.available(score, setOf(ref(c))).map { it.name })
        assertEquals(emptyList(), ArticulationEdits.available(s, setOf(ref(c))))
    }
}
