package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.CurveItem
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class SlurTest {
    private var n = 0
    private fun note(step: Step, octave: Int, to: ElementId? = null) =
        NoteEvent(ElementId("s${n++}"), listOf(Note(Pitch(step, octave))), Duration.QUARTER, slurTo = to)

    private fun score(vararg measures: List<NoteEvent>) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Flute",
                measures.mapIndexed { i, events ->
                    Measure.singleStaff(
                        ElementId("m$i"),
                        events,
                        Clef.TREBLE.takeIf { i == 0 },
                        KeySignature.C_MAJOR.takeIf { i == 0 },
                        TimeSignature(4, 4).takeIf { i == 0 },
                    )
                },
            ),
        ),
    )

    private fun page(score: Score) = ScoreLayouter().layout(score).pages.first()

    /** The slurs drawn: curves without an owner (ties belong to their note). */
    private fun slurs(page: PageLayout) = page.items.filterIsInstance<CurveItem>().filter { it.owner == null }

    private fun heads(page: PageLayout) = page.items.filterIsInstance<GlyphItem>().filter {
        it.glyph ==
            Glyph.NoteheadBlack
    }

    @Test
    fun `a slur over notes whose stems point down goes above them, by the noteheads, and under stems up, below`() {
        val g = note(Step.G, 5)
        val high = page(score(listOf(note(Step.C, 5, g.id), note(Step.E, 5), note(Step.F, 5), g)))
        val above = slurs(high).single()
        assertTrue(above.height < 0, "bows up")
        val (first, last) = heads(high).sortedBy { it.x }.let { it.first().bounds to it.last().bounds }
        assertTrue(above.y1 in first.top - 1f..first.top, "it starts just above C 5's notehead")
        assertTrue(above.y2 in last.top - 1f..last.top, "it ends just above G 5's notehead")
        val f = note(Step.F, 4)
        val low = page(score(listOf(note(Step.C, 4, f.id), note(Step.D, 4), note(Step.E, 4), f)))
        assertTrue(slurs(low).single().height > 0, "bows down")
    }

    @Test
    fun `a slur bows high enough to clear a higher note under it`() {
        val e = note(Step.E, 5)
        val p = page(score(listOf(note(Step.C, 5, e.id), note(Step.A, 5), note(Step.D, 5), e)))
        val slur = slurs(p).single()
        val a5 = heads(p).sortedBy { it.x }[1].bounds
        val u = ((a5.left + a5.right) / 2 - slur.x1) / (slur.x2 - slur.x1)
        val curve = slur.y1 + (slur.y2 - slur.y1) * u + 4 * u * (1 - u) * slur.height
        assertTrue(curve < a5.top, "the curve, at $curve, is above A 5's notehead at ${a5.top}")
    }

    @Test
    fun `a slur across a line break is drawn on both lines`() {
        val measures = List(12) { listOf(note(Step.C, 5), note(Step.D, 5), note(Step.E, 5), note(Step.F, 5)) }
            .toMutableList()
        val layout = ScoreLayouter().layout(score(*measures.toTypedArray()))
        val firstLine = layout.pages.first().systems.first().measures.size
        val end = measures[firstLine].first()
        measures[firstLine - 1] =
            measures[firstLine - 1].dropLast(1) + measures[firstLine - 1].last().copy(slurTo = end.id)
        val page = ScoreLayouter().layout(score(*measures.toTypedArray())).pages.first()
        assertEquals(2, slurs(page).size, "the end of the first line, and the start of the second")
    }

    @Test
    fun `slurs are spoken with the notes they start and end on`() {
        val e = note(Step.E, 5)
        val d = note(Step.D, 5)
        val c = note(Step.C, 5, d.id)
        val s = score(listOf(c, d.copy(slurTo = e.id), e, note(Step.F, 5)))
        val describer = ScoreDescriber(s)
        assertEquals(
            "C 5, quarter note, slur starts, beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(c.id, 0)),
        )
        assertEquals(
            "D 5, quarter note, slur ends, slur starts, beat 2, measure 1",
            describer.describe(ElementRef.NoteRef(d.id, 0)),
        )
        assertEquals("E 5, quarter note, slur ends, beat 3, measure 1", describer.describe(ElementRef.NoteRef(e.id, 0)))
    }
}
