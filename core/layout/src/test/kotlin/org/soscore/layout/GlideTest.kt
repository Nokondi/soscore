package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.WavyLineItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.KeySignature
import org.soscore.model.LongScore
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class GlideTest {
    private var n = 0
    private fun note(step: Step, octave: Int, alter: Int = 0, glide: Glide? = null) =
        NoteEvent(ElementId("g${n++}"), listOf(Note(Pitch(step, octave, alter))), Duration.QUARTER, glide = glide)

    private fun score(vararg events: Event) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Violin",
                listOf(
                    Measure.singleStaff(
                        ElementId("m"),
                        events.toList(),
                        Clef.TREBLE,
                        KeySignature.C_MAJOR,
                        TimeSignature(4, 4),
                    ),
                ),
            ),
        ),
    )

    private fun page(score: Score) = ScoreLayouter().layout(score).pages.first()

    private fun head(page: PageLayout, id: ElementId) = page.items.filterIsInstance<GlyphItem>().single {
        it.glyph == Glyph.NoteheadBlack && (it.owner as? ElementRef.NoteRef)?.eventId == id
    }.bounds

    @Test
    fun `a glissando is a wavy line from just right of its note to just left of the next and its accidental`() {
        val c = note(Step.C, 4, glide = Glide.GLISSANDO)
        val g = note(Step.G, 4, alter = 1)
        val page = page(score(c, g, note(Step.C, 5), note(Step.C, 5)))
        val wave = page.items.filterIsInstance<WavyLineItem>().single { it.owner == ElementRef.EventRef(c.id) }
        val from = head(page, c.id)
        val to = head(page, g.id)
        val sharp = page.items.filterIsInstance<GlyphItem>().single { it.glyph == Glyph.AccidentalSharp }.bounds
        assertTrue(wave.x1 > from.right, "after the C")
        assertTrue(wave.x2 < sharp.left, "before the G's sharp")
        assertTrue(wave.y2 < wave.y1, "rising to the higher note")
        assertEquals((from.top + from.bottom) / 2, wave.y1, 0.01f)
        assertEquals((to.top + to.bottom) / 2, wave.y2, 0.01f)
    }

    @Test
    fun `a slide is a straight line, and a glide to a rest isn't drawn`() {
        val e = note(Step.E, 5, glide = Glide.SLIDE)
        val c = note(Step.C, 5)
        val toRest = note(Step.D, 5, glide = Glide.GLISSANDO)
        val rest = org.soscore.model.RestEvent(ElementId("r"), Duration.QUARTER)
        val page = page(score(e, c, toRest, rest))
        val slide = page.items.filterIsInstance<LineItem>().filter { it.owner == ElementRef.EventRef(e.id) }
        assertEquals(1, slide.filter { it.x1 != it.x2 }.size, "one slanting line, beside the stem")
        assertTrue(slide.single { it.x1 != it.x2 }.let { it.y2 > it.y1 }, "falling to the lower note")
        assertEquals(emptyList(), page.items.filterIsInstance<WavyLineItem>(), "nothing to the rest")
    }

    @Test
    fun `a glide is spoken with the note it starts from`() {
        val c = note(Step.C, 4, glide = Glide.GLISSANDO)
        val describer = ScoreDescriber(score(c, note(Step.G, 4), note(Step.C, 5), note(Step.C, 5)))
        assertEquals(
            "C 4, quarter note, glissando to G 4, beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(c.id, 0)),
        )
    }

    @Test
    fun `a glide across a line break runs to the end of one line and from the start of the next`() {
        val long = LongScore.create(measures = 30)
        val layouter = ScoreLayouter()
        val systems = layouter.layout(long).pages.first().systems
        val lastOfFirst = long.parts[0].measures.indexOfFirst { it.id == systems[0].measures.last().measureId }
        // The last note of the first line glides to the first of the next.
        val measures = long.parts[0].measures.toMutableList()
        val m = measures[lastOfFirst]
        val events = m.staves[0].events.toMutableList()
        val i = events.indexOfLast { it is NoteEvent }
        val glider = (events[i] as NoteEvent).copy(glide = Glide.SLIDE)
        events[i] = glider
        assertTrue(i == events.lastIndex, "the line's last event is a note")
        measures[lastOfFirst] = m.withEvents(events, 0)
        val score = long.copy(parts = listOf(long.parts[0].copy(measures = measures)) + long.parts.drop(1))
        val next = score.parts[0].measures[lastOfFirst + 1].staves[0].events.first()
        val layout = layouter.layout(score)
        assertEquals(ScoreLayouter().layout(score), layout, "as drawn afresh")
        assertTrue(next is NoteEvent, "the next line starts with a note")
        val lines = layout.pages.first().parts.map { part ->
            part.items.filterIsInstance<LineItem>().filter {
                it.owner == ElementRef.EventRef(glider.id) &&
                    it.x1 != it.x2
            }
        }
        assertEquals(2, lines.count { it.isNotEmpty() }, "on both lines")
    }
}
