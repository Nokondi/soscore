package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Arpeggio
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

class ArpeggioEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef = ElementRef.NoteRef(e.id, 0)

    private fun toggle(arpeggio: Arpeggio, score: Score, vararg selected: Event): EditResult {
        val selection = selected.map(::ref).toSet()
        return ArpeggioEdits.toggle(arpeggio, score, selection).apply(score, selection, IdSource.counting())
    }

    private fun arpeggio(score: Score, e: Event) =
        score.parts[0].measures.flatMap { m -> m.staves[0].events }.filterIsInstance<NoteEvent>().single {
            it.id == e.id
        }.arpeggio

    @Test
    fun `an arpeggio goes on a chord, another replaces it, and the same again takes it off`() {
        val s = n.score("C4+E4+G4h D4+F4h")
        val c = s.find("C4+E4+G4h")
        val up = assertIs<EditResult.Done>(toggle(Arpeggio.UP, s, c))
        assertEquals(Arpeggio.UP, arpeggio(up.score, c))
        assertEquals("Added arpeggio up", up.done)
        val down = assertIs<EditResult.Done>(toggle(Arpeggio.DOWN, up.score, c))
        assertEquals(Arpeggio.DOWN, arpeggio(down.score, c))
        val off = assertIs<EditResult.Done>(toggle(Arpeggio.DOWN, down.score, c))
        assertEquals(null, arpeggio(off.score, c))
        assertEquals("Removed the arpeggio", off.done)
    }

    @Test
    fun `a single note can't have an arpeggio, and several chords take one each`() {
        val s = n.score("C5q D4+F4q E4+G4q F5q")
        assertEquals(
            "Only a chord can have an arpeggio. Select a chord first.",
            assertIs<EditResult.Refused>(toggle(Arpeggio.PLAIN, s, s.find("C5q"))).reason,
        )
        val both =
            assertIs<EditResult.Done>(toggle(Arpeggio.PLAIN, s, s.find("C5q"), s.find("D4+F4q"), s.find("E4+G4q")))
        assertEquals("Added arpeggio to 2 chords", both.done)
        assertEquals(Arpeggio.PLAIN, arpeggio(both.score, s.find("E4+G4q")))
    }

    @Test
    fun `a chord split over a barline is rolled where it's struck, on its first part`() {
        val s = n.score("C5h D4+F4h", "R")
        val chord = s.find("D4+F4h")
        val score = assertIs<EditResult.Done>(toggle(Arpeggio.UP, s, chord)).score
        val longer = assertIs<EditResult.Done>(
            LengthEdits.longer.apply(score, setOf(ref(score.find("D4+F4h"))), IdSource.counting()),
        )
        val (first, last) = longer.score.parts[0].measures.map { m ->
            m.staves[0].events.first { Notation.text(it).startsWith("D4") } as NoteEvent
        }
        assertEquals(Arpeggio.UP, first.arpeggio)
        assertEquals(null, last.arpeggio)
    }

    @Test
    fun `the one selected chord's arpeggio can be taken off as an action`() {
        val s = n.score("C4+E4h D4+F4h")
        val c = s.find("C4+E4h")
        val score = assertIs<EditResult.Done>(toggle(Arpeggio.PLAIN, s, c)).score
        assertEquals(listOf("Remove arpeggio"), ArpeggioEdits.available(score, setOf(ref(c))).map { it.name })
        assertEquals(emptyList(), ArpeggioEdits.available(s, setOf(ref(c))))
    }
}
