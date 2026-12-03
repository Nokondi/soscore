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

class TieTest {
    private var n = 0
    private fun id() = ElementId("t${n++}")
    private fun note(step: Step, octave: Int, alter: Int = 0, tied: Boolean = false, d: Duration = Duration.HALF) =
        NoteEvent(id(), listOf(Note(Pitch(step, octave, alter), tied)), d)
    private fun measure(vararg events: Event, first: Boolean = false) =
        Measure.singleStaff(id(), events.toList(), Clef.TREBLE.takeIf { first }, KeySignature.C_MAJOR.takeIf { first })
            .copy(time = TimeSignature(4, 4).takeIf { first })
    private fun score(vararg measures: Measure) =
        Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Oboe", measures.toList())))

    private fun curves(page: PageLayout) = page.items.filterIsInstance<CurveItem>()
    private fun head(page: PageLayout, event: NoteEvent) =
        page.items.filterIsInstance<GlyphItem>().single { (it.owner as? ElementRef.NoteRef)?.eventId == event.id }

    @Test
    fun `a tie joins two notes, bowing away from the stems`() {
        val low = note(Step.G, 4, tied = true)
        val lowEnd = note(Step.G, 4)
        val high = note(Step.D, 5, tied = true)
        val highEnd = note(Step.D, 5)
        val page = ScoreLayouter().layout(
            score(measure(low, lowEnd, first = true), measure(high, highEnd)),
        ).pages.single()
        val (lowTie, highTie) = curves(page)
        // Between the heads: from after the first to before the second.
        assertTrue(lowTie.x1 > head(page, low).bounds.right && lowTie.x2 < head(page, lowEnd).x)
        assertTrue(lowTie.height > 0, "stem up, so the tie bows down")
        assertTrue(lowTie.y1 > head(page, low).y)
        assertTrue(highTie.height < 0, "stem down, so the tie bows up")
        assertEquals(ElementRef.NoteRef(low.id, 0), lowTie.owner, "highlighted with the note it starts from")
    }

    @Test
    fun `in a chord the upper notes' ties bow up and the lower notes' down`() {
        val chord =
            NoteEvent(id(), listOf(Step.C, Step.E, Step.G).map { Note(Pitch(it, 4), tiedToNext = true) }, Duration.HALF)
        val next = NoteEvent(id(), listOf(Step.C, Step.E, Step.G).map { Note(Pitch(it, 4)) }, Duration.HALF)
        val page = ScoreLayouter().layout(score(measure(chord, next, first = true))).pages.single()
        // Notes C, E and G, bottom to top; the stem is up, so the middle note's tie bows down.
        val byNote = curves(page).associateBy { (it.owner as ElementRef.NoteRef).noteIndex }
        assertTrue(byNote.getValue(0).height > 0)
        assertTrue(byNote.getValue(1).height > 0)
        assertTrue(byNote.getValue(2).height < 0)
    }

    @Test
    fun `a tie across a line break is drawn in two halves`() {
        val measures = (0 until 30).map { i ->
            measure(note(Step.A, 4, d = Duration.WHOLE, tied = true), first = i == 0)
        }
        val layout = ScoreLayouter().layout(score(*measures.toTypedArray()))
        val systems = layout.pages.flatMap { it.systems }
        assertTrue(systems.size > 1)
        val firstPage = layout.pages.first()
        val firstLine = firstPage.systems[0]
        val secondLine = firstPage.systems[1]
        val ties = curves(firstPage)
        // The last note of the first line is tied on: its tie runs to the end of the line.
        val lineEnders = ties.filter { it.y1 < secondLine.top && it.x2 > firstLine.right - 2f }
        assertEquals(1, lineEnders.size)
        // And the first note of the next line is reached by a tie starting before it.
        val firstNoteNextLine = firstPage.items.filterIsInstance<GlyphItem>()
            .filter { it.owner is ElementRef.NoteRef && it.y > secondLine.top - 2f && it.y < secondLine.bottom + 2f }
            .minBy { it.x }
        assertTrue(
            ties.any {
                it.y1 > secondLine.top - 2f && it.x2 < firstNoteNextLine.x &&
                    it.x2 > firstNoteNextLine.x - 1f
            },
        )
    }

    @Test
    fun `a note tied over a barline shows no accidental, but the next one does`() {
        val fSharp = note(Step.F, 4, Pitch.SHARP, tied = true, d = Duration.WHOLE)
        val tiedOver = note(Step.F, 4, Pitch.SHARP)
        val again = note(Step.F, 4, Pitch.SHARP)
        val s = score(measure(fSharp, first = true), measure(tiedOver, again))
        val page = ScoreLayouter().layout(s).pages.single()
        val sharps = page.items.filterIsInstance<GlyphItem>().filter { it.glyph == Glyph.AccidentalSharp }
        assertEquals(listOf(fSharp.id, again.id), sharps.map { (it.owner as ElementRef.NoteRef).eventId })
    }

    @Test
    fun `ties are spoken with the notes they join`() {
        val a = note(Step.F, 4, tied = true)
        val b = NoteEvent(id(), listOf(Note(Pitch(Step.F, 4), tiedToNext = true)), Duration.HALF)
        val c = note(Step.F, 4)
        val s = score(measure(a, b, first = true), measure(c, note(Step.G, 4)))
        val describe = ScoreDescriber(s)::describe
        assertEquals("F 4, half note, tied to the next note, beat 1, measure 1", describe(ElementRef.NoteRef(a.id, 0)))
        assertEquals(
            "F 4, half note, tied from the previous note and to the next, beat 3, measure 1",
            describe(ElementRef.NoteRef(b.id, 0)),
        )
        assertEquals(
            "F 4, half note, tied from the previous note, beat 1, measure 2",
            describe(ElementRef.NoteRef(c.id, 0)),
        )
    }

    @Test
    fun `a tie across a clef change ends at each note's own height`() {
        // G4 sits on the treble staff's second line; after a change to bass clef the same pitch is above the staff.
        val start = note(Step.G, 4, tied = true)
        val end = note(Step.G, 4)
        val second = measure(end, note(Step.C, 4)).withClef(Clef.BASS)
        val page = ScoreLayouter().layout(score(measure(note(Step.C, 5), start, first = true), second)).pages.single()
        val tie = curves(page).single()
        val offset = tie.y1 - head(page, start).y
        assertTrue(head(page, start).y != head(page, end).y, "the clef moves the pitch")
        assertEquals(head(page, end).y + offset, tie.y2, 0.001f, "the tie reaches the second note")
    }
}
