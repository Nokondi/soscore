package org.soscore.layout

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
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
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class BeamTest {
    private var n = 0
    private fun note(step: Step, octave: Int, value: NoteValue = NoteValue.EIGHTH, dots: Int = 0) =
        NoteEvent(ElementId("b${n++}"), listOf(Note(Pitch(step, octave))), Duration(value, dots))
    private fun page(vararg events: Event, time: TimeSignature = TimeSignature(2, 4)): PageLayout {
        val m = Measure.singleStaff(ElementId("m"), events.toList(), Clef.TREBLE, KeySignature.C_MAJOR, time)
        return ScoreLayouter().layout(
            Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Flute", listOf(m)))),
        ).pages.single()
    }

    private fun stems(page: PageLayout) =
        page.items.filterIsInstance<LineItem>().filter { it.x1 == it.x2 && it.owner is ElementRef.EventRef }
    private fun beams(page: PageLayout) =
        page.items.filterIsInstance<LineItem>().filter { it.owner == null && it.x1 != it.x2 && it.thickness == 0.5f }
    private fun flags(page: PageLayout) =
        page.items.filterIsInstance<GlyphItem>().filter { it.glyph.name.startsWith("Flag") }

    @Test
    fun `beamed eighths share a beam and lose their flags`() {
        val p = page(note(Step.E, 4), note(Step.G, 4), note(Step.B, 4), note(Step.D, 5))
        assertEquals(emptyList(), flags(p))
        assertEquals(2, beams(p).size, "one beam per beat in 2/4")
        // Each stem ends on its beam's outer edge: above the beam's middle for stems up, below for stems down.
        val stems = stems(p)
        for (beam in beams(p)) {
            val slope = (beam.y2 - beam.y1) / (beam.x2 - beam.x1)
            val ends = stems.filter { it.x1 in beam.x1..beam.x2 }
            assertEquals(2, ends.size)
            for (stem in ends) {
                val up = stem.y2 < stem.y1
                val middle = beam.y1 + slope * (stem.x1 - beam.x1)
                assertEquals(if (up) middle - 0.25f else middle + 0.25f, stem.y2, 0.01f)
            }
        }
    }

    @Test
    fun `a group's stems all point the same way, chosen from all its notes`() {
        // Alone, the low E would have its stem up and the high A down; beamed, the high A wins.
        val p = page(note(Step.E, 4), note(Step.A, 5), note(Step.C, 5), note(Step.C, 5))
        val stems = stems(p).sortedBy { it.x1 }
        // Stems are drawn from the note to the beam: down where the end is below the start.
        assertEquals(listOf(true, true), stems.take(2).map { it.y2 > it.y1 }, "both down, for the high A")
    }

    @Test
    fun `sixteenths get a second beam, and a lone sixteenth a hook`() {
        val p =
            page(
                note(Step.C, 5, NoteValue.EIGHTH, dots = 1),
                note(Step.D, 5, NoteValue.SIXTEENTH),
                *Array(4) {
                    note(Step.E, 5, NoteValue.SIXTEENTH)
                },
            )
        val beams = beams(p)
        // Beat 1: a main beam and a hook. Beat 2: a main beam and a second beam.
        assertEquals(4, beams.size)
        val hook = beams.minBy { abs(it.x2 - it.x1) }
        assertTrue(abs(hook.x2 - hook.x1) < 2f, "the hook is short")
    }

    @Test
    fun `beams slope with the notes, but not too steeply`() {
        val p = page(note(Step.C, 4), note(Step.C, 6), time = TimeSignature(1, 4))
        val beam = beams(p).single()
        // The limit is on the rise between the first and last stems; the beam runs a little past each.
        val (first, last) = stems(p).sortedBy { it.x1 }.map { it.x1 }
        val rise = (beam.y2 - beam.y1) / (beam.x2 - beam.x1) * (last - first)
        assertTrue(abs(rise) <= 1.0001f, "rises $rise")
        assertTrue(beam.y2 < beam.y1, "rises toward the higher note")
    }
}
