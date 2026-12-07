package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.WavyLineItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Arpeggio
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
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

class ArpeggioTest {
    private var n = 0

    /** A quarter-note chord of C 4, F sharp 4 and A 4. */
    private fun chord(arpeggio: Arpeggio?) = NoteEvent(
        ElementId("c${n++}"),
        listOf(Note(Pitch(Step.C, 4)), Note(Pitch(Step.F, 4, 1)), Note(Pitch(Step.A, 4))),
        Duration.QUARTER,
        arpeggio = arpeggio,
    )

    private fun score(vararg events: Event) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Piano",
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

    private fun owned(page: PageLayout, id: ElementId) = page.items.filter { it.owner == ElementRef.EventRef(id) }

    /** The sides of [id]'s arrowhead: the lines it owns that slant, as its stem doesn't. */
    private fun arrow(page: PageLayout, id: ElementId) =
        owned(page, id).filterIsInstance<LineItem>().filter { it.x1 != it.x2 }

    private fun heads(page: PageLayout, id: ElementId) = page.items.filterIsInstance<GlyphItem>().filter {
        it.glyph == Glyph.NoteheadBlack && (it.owner as? ElementRef.NoteRef)?.eventId == id
    }

    @Test
    fun `an arpeggio is a wavy line left of the chord and its accidentals, past its outer notes`() {
        val rolled = chord(Arpeggio.PLAIN)
        val page = page(score(rolled, chord(null), chord(null), chord(null)))
        val wave = owned(page, rolled.id).filterIsInstance<WavyLineItem>().single()
        val heads = heads(page, rolled.id).map { it.bounds }
        val sharp = page.items.filterIsInstance<GlyphItem>().first { it.glyph == Glyph.AccidentalSharp }.bounds
        assertEquals(wave.x1, wave.x2, "upright")
        assertTrue(wave.x1 + wave.amplitude < sharp.left, "left of the sharp")
        assertTrue(minOf(wave.y1, wave.y2) < heads.minOf { it.top }, "above the highest note")
        assertTrue(maxOf(wave.y1, wave.y2) > heads.maxOf { it.bottom }, "below the lowest note")
        assertEquals(emptyList(), arrow(page, rolled.id), "no arrowhead")
    }

    @Test
    fun `an arrowhead points the way the chord is rolled`() {
        val up = chord(Arpeggio.UP)
        val down = chord(Arpeggio.DOWN)
        val page = page(score(up, down, chord(null), chord(null)))
        for ((event, upwards) in listOf(up to true, down to false)) {
            val wave = owned(page, event.id).filterIsInstance<WavyLineItem>().single()
            val arrow = arrow(page, event.id)
            assertEquals(2, arrow.size)
            val tip = if (upwards) arrow.minOf { minOf(it.y1, it.y2) } else arrow.maxOf { maxOf(it.y1, it.y2) }
            if (upwards) {
                assertTrue(tip < minOf(wave.y1, wave.y2), "the tip is above the line")
            } else {
                assertTrue(tip > maxOf(wave.y1, wave.y2), "the tip is below the line")
            }
        }
    }

    @Test
    fun `an arpeggio makes room for itself`() {
        fun gap(arpeggio: Arpeggio?): Float {
            val first = chord(null)
            val second = chord(arpeggio)
            val page = page(score(first, second, chord(null), chord(null)))
            return heads(page, second.id).minOf { it.bounds.left } - heads(page, first.id).maxOf { it.bounds.right }
        }
        assertTrue(gap(Arpeggio.UP) > gap(null) + Engraving.ARPEGGIO_WIDTH / 2, "${gap(Arpeggio.UP)}, ${gap(null)}")
    }

    @Test
    fun `an arpeggio is spoken with its chord, after its length`() {
        val rolled = chord(Arpeggio.UP)
        val describer = ScoreDescriber(score(rolled, chord(null), chord(null), chord(null)))
        assertEquals(
            "chord of C 4, F sharp 4, A 4, quarter notes, arpeggio up, beat 1, measure 1",
            describer.describe(ElementRef.EventRef(rolled.id)),
        )
        assertEquals(
            "C 4, quarter note, note 1 of 3 in chord, arpeggio up, beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(rolled.id, 0)),
        )
    }
}
