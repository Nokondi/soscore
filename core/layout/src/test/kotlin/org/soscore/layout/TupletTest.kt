package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.model.Tuplet

class TupletTest {
    private var n = 0
    private val eighths = Tuplet.triplet(NoteValue.EIGHTH)
    private fun triplet(value: NoteValue = NoteValue.EIGHTH) = Duration(value, tuplet = eighths)
    private fun note(step: Step, octave: Int, d: Duration = triplet()) =
        NoteEvent(ElementId("t${n++}"), listOf(Note(Pitch(step, octave))), d)
    private fun rest(d: Duration = triplet()) = RestEvent(ElementId("t${n++}"), d)

    private fun score(vararg events: Event) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Flute",
                listOf(
                    Measure.singleStaff(
                        ElementId("m"),
                        events.toList(),
                        Clef.TREBLE,
                        KeySignature.C_MAJOR,
                        TimeSignature(2, 4),
                    ),
                ),
            ),
        ),
    )

    private fun page(vararg events: Event): PageLayout = ScoreLayouter().layout(score(*events)).pages.single()

    private fun numbers(page: PageLayout) = page.items.filterIsInstance<GlyphItem>().filter {
        it.glyph.name.startsWith("Tuplet")
    }

    private val bracketThickness = Bravura.engravingDefaults.tupletBracketThickness

    /** Lines as thick as a tuplet bracket, but not the barlines, which are as thin. */
    private fun brackets(page: PageLayout) = page.items.filterIsInstance<LineItem>().filter {
        it.owner == null && it.thickness == bracketThickness && kotlin.math.abs(it.y2 - it.y1) < Staff.HEIGHT
    }

    private fun staffTop(page: PageLayout) = page.systems.single().staves.single().top

    @Test
    fun `a beamed triplet has its number over the beam, and no bracket`() {
        val p = page(note(Step.E, 4), note(Step.G, 4), note(Step.B, 4), note(Step.C, 5, Duration.QUARTER))
        val three = numbers(p).single()
        assertEquals(Glyph.Tuplet3, three.glyph)
        assertEquals(emptyList(), brackets(p))
        // Stems up, so above: clear of the stems and beam, and outside the staff.
        val stems = p.items.filterIsInstance<LineItem>().filter { it.x1 == it.x2 && it.owner is ElementRef.EventRef }
        val highest = stems.take(3).minOf { minOf(it.y1, it.y2) }
        assertTrue(three.bounds.bottom < highest, "${three.bounds} above the stems' ends at $highest")
        assertTrue(three.bounds.bottom < staffTop(p))
        // Centred over the group, from the first notehead to the last.
        val heads = p.items.filterIsInstance<GlyphItem>().filter { it.glyph == Glyph.NoteheadBlack }.take(3)
        val middle = (heads.first().bounds.left + heads.last().bounds.right) / 2
        assertEquals(middle, (three.bounds.left + three.bounds.right) / 2, 0.1f)
    }

    @Test
    fun `a triplet with a rest has a bracket, broken for its number, turned toward the notes`() {
        val p = page(note(Step.E, 4), rest(), note(Step.G, 4), note(Step.C, 5, Duration.QUARTER))
        val three = numbers(p).single()
        val lines = brackets(p)
        assertEquals(4, lines.size, "two ends and two halves")
        val (across, ends) = lines.partition { it.y1 == it.y2 }
        assertTrue(across.all { it.x2 < three.bounds.left || it.x1 > three.bounds.right }, "not through the number")
        assertTrue(ends.all { maxOf(it.y1, it.y2) > across.first().y1 }, "the ends turn down, toward the notes")
    }

    @Test
    fun `a triplet whose stems point down has its number below the staff`() {
        val p = page(note(Step.C, 5), note(Step.D, 5), note(Step.E, 5), note(Step.F, 5, Duration.QUARTER))
        val three = numbers(p).single()
        assertTrue(three.bounds.top > staffTop(p) + Staff.HEIGHT, "${three.bounds} below the staff")
    }

    @Test
    fun `quintuplets and longer show their number, a digit at a time`() {
        val quintuplet = Duration(NoteValue.SIXTEENTH, tuplet = Tuplet(5, 4, NoteValue.SIXTEENTH))
        val ten = Duration(NoteValue.THIRTY_SECOND, tuplet = Tuplet(10, 8, NoteValue.THIRTY_SECOND))
        val p = page(*Array(5) { note(Step.A, 4, quintuplet) }, *Array(10) { note(Step.B, 4, ten) })
        assertEquals(listOf(Glyph.Tuplet5, Glyph.Tuplet1, Glyph.Tuplet0), numbers(p).map { it.glyph })
    }

    @Test
    fun `a tuplet's notes say so in their length`() {
        val first = note(Step.A, 4)
        val second = note(Step.B, 4, triplet(NoteValue.QUARTER))
        val rest = rest(Duration.QUARTER)
        val describer = ScoreDescriber(score(first, second, rest))
        assertEquals("A 4, triplet eighth note, beat 1, measure 1", describer.describe(ElementRef.NoteRef(first.id, 0)))
        assertEquals(
            "B 4, triplet quarter note, after beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(second.id, 0)),
        )
        assertEquals(
            "quintuplet dotted sixteenth",
            Descriptions.durationValue(
                Duration(NoteValue.SIXTEENTH, dots = 1, tuplet = Tuplet(5, 4, NoteValue.SIXTEENTH)),
            ),
        )
        val twelve = Duration(NoteValue.THIRTY_SECOND, tuplet = Tuplet(12, 8, NoteValue.THIRTY_SECOND))
        assertEquals("12-tuplet thirty-second", Descriptions.durationValue(twelve))
    }
}
