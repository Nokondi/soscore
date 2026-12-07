package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Articulation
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
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

class ArticulationTest {
    private var n = 0
    private fun note(step: Step, octave: Int, vararg marks: Articulation) = NoteEvent(
        ElementId("a${n++}"),
        listOf(Note(Pitch(step, octave))),
        Duration.QUARTER,
        articulations = marks.toSet(),
    )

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
                        TimeSignature(4, 4),
                    ),
                ),
            ),
        ),
    )

    private val layouter = ScoreLayouter()
    private fun page(score: Score) = layouter.layout(score).pages.first()

    private fun glyphs(page: PageLayout, glyph: Glyph) = page.items.filterIsInstance<GlyphItem>().filter {
        it.glyph == glyph
    }

    private fun head(page: PageLayout, id: ElementId) = page.items.filterIsInstance<GlyphItem>().single {
        it.glyph == Glyph.NoteheadBlack && (it.owner as? ElementRef.NoteRef)?.eventId == id
    }

    @Test
    fun `articulations go on the notehead side, away from the stem, the staccato nearest`() {
        // A low note's stem points up, so its marks go below; a high note's points down, so above.
        val low = note(Step.E, 4, Articulation.STACCATO, Articulation.ACCENT)
        val high = note(Step.A, 5, Articulation.TENUTO, Articulation.MARCATO)
        val page = page(score(low, high, note(Step.C, 5), note(Step.C, 5)))
        val lowHead = head(page, low.id).bounds
        val dot = glyphs(page, Glyph.ArticStaccatoBelow).single().bounds
        val accent = glyphs(page, Glyph.ArticAccentBelow).single().bounds
        assertTrue(dot.top > lowHead.bottom, "the staccato is below the note")
        assertTrue(accent.top > dot.bottom, "the accent is further out than the staccato")
        assertEquals((lowHead.left + lowHead.right) / 2, (dot.left + dot.right) / 2, 0.01f)
        val highHead = head(page, high.id).bounds
        val line = glyphs(page, Glyph.ArticTenutoAbove).single().bounds
        val marcato = glyphs(page, Glyph.ArticMarcatoAbove).single().bounds
        assertTrue(line.bottom < highHead.top, "the tenuto is above the note")
        assertTrue(marcato.bottom < line.top, "the marcato is further out than the tenuto")
    }

    @Test
    fun `a staccato by a note in the staff sits in a space, not on a line`() {
        // B 4 is on the middle line, stem down: a staff space above it is the fourth line, so the dot goes on up
        // into the top space, half a space below the top line.
        val b = note(Step.B, 4, Articulation.STACCATO)
        val page = page(score(b, note(Step.C, 5), note(Step.C, 5), note(Step.C, 5)))
        val dot = glyphs(page, Glyph.ArticStaccatoAbove).single().bounds
        val staffTop = page.systems.first().staves.first().top
        assertEquals(staffTop + 0.5f, (dot.top + dot.bottom) / 2, 0.01f)
    }

    @Test
    fun `a staccato and a tenuto together each take a space, the tenuto past the staff, not on its top line`() {
        // C 5 is in the third space, stem down: the dot goes in the top space, the line just above the staff.
        val c = note(Step.C, 5, Articulation.STACCATO, Articulation.TENUTO)
        val page = page(score(c, note(Step.C, 5), note(Step.C, 5), note(Step.C, 5)))
        val staffTop = page.systems.first().staves.first().top
        val dot = glyphs(page, Glyph.ArticStaccatoAbove).single().bounds
        val line = glyphs(page, Glyph.ArticTenutoAbove).single().bounds
        assertEquals(staffTop + 0.5f, (dot.top + dot.bottom) / 2, 0.01f)
        assertEquals(staffTop - 0.5f, (line.top + line.bottom) / 2, 0.01f)
    }

    @Test
    fun `a fermata goes above the staff, over a note or a rest`() {
        val c = note(Step.C, 4, Articulation.FERMATA)
        val rest = RestEvent(ElementId("r"), Duration.QUARTER, articulations = setOf(Articulation.FERMATA))
        val page = page(score(c, rest, note(Step.C, 6, Articulation.FERMATA), note(Step.C, 5)))
        val fermatas = glyphs(page, Glyph.FermataAbove)
        assertEquals(3, fermatas.size)
        val staffTop = page.systems.first().staves.first().top
        assertTrue(fermatas.all { it.bounds.bottom < staffTop }, "every fermata is above the staff")
        // Over C 6, with its ledger lines, it clears the note.
        val highHead = page.items.filterIsInstance<GlyphItem>().filter { it.glyph == Glyph.NoteheadBlack }
            .minBy { it.bounds.top }.bounds
        assertTrue(fermatas.any { it.bounds.bottom < highHead.top })
    }

    @Test
    fun `articulations are spoken with their note, after its length`() {
        val c = note(Step.C, 5, Articulation.STACCATO, Articulation.ACCENT)
        val rest = RestEvent(ElementId("r"), Duration.QUARTER, articulations = setOf(Articulation.FERMATA))
        val describer = ScoreDescriber(score(c, rest, note(Step.C, 5), note(Step.C, 5)))
        assertEquals(
            "C 5, quarter note, staccato, accent, beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(c.id, 0)),
        )
        assertEquals("quarter rest, fermata, beat 2, measure 1", describer.describe(ElementRef.EventRef(rest.id)))
    }
}
