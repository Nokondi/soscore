package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.Score

class PedalEditsTest {
    private val n = Notation()
    private val q = Duration.QUARTER.ticks

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    private fun pedals(score: Score) = score.parts[0].measures.flatMap { m ->
        m.directions.mapNotNull { d -> (d.content as? DirectionContent.Pedal)?.let { d.offset to it } }
    }

    @Test
    fun `a pedal goes under a note to the end of its measure, and is lengthened and shortened a note at a time`() {
        val s = n.score("C3q D3q E3h", "F3w")
        val added = done(PedalEdits.add(line = true, sign = true), s, setOf(ElementRef.NoteRef(s.find("D3q").id, 0)))
        assertEquals(listOf(q to DirectionContent.Pedal(3 * q)), pedals(added.score))
        val longer = done(PedalEdits.lengthen, added.score, added.selection)
        assertEquals(7 * q, pedals(longer.score).single().second.length, "on to the next measure's end")
        assertEquals("Lengthen pedal", PedalEdits.lengthen.name)
        val shorter = done(PedalEdits.shorten, longer.score, longer.selection)
        assertEquals(3 * q, pedals(shorter.score).single().second.length)
        assertEquals(
            listOf("Lengthen pedal", "Shorten pedal"),
            PedalEdits.available(shorter.score, shorter.selection).map {
                it.name
            },
        )
    }

    @Test
    fun `a pedal goes under a selected range, and in Add mode under the cursor's note`() {
        val s = n.score("C3w", "D3w", "E3w")
        val range = Ranges.selection(s, Ranges.range(s, 0, 1, 0, 0))
        assertEquals(
            listOf(0 to DirectionContent.Pedal(8 * q, line = false, sign = true)),
            pedals(done(PedalEdits.add(false, true), s, range).score),
        )
        val cursor = InputCursor(0, 0, 2, 0, 0)
        assertEquals(
            listOf(0 to DirectionContent.Pedal(4 * q, line = true, sign = false)),
            pedals(done(PedalEdits.add(true, false, cursor), s, emptySet()).score),
        )
    }
}
