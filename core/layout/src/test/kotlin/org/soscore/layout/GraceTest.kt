package org.soscore.layout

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
import org.soscore.model.Grace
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

class GraceTest {
    private var n = 0
    private fun note(step: Step, octave: Int, vararg graces: Grace) =
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(step, octave))), Duration.QUARTER, graces = graces.toList())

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

    private fun layout(score: Score) = ScoreLayouter().layout(score)

    private fun heads(page: PageLayout, ref: (ElementRef?) -> Boolean) =
        page.items.filterIsInstance<GlyphItem>().filter { it.glyph == Glyph.NoteheadBlack && ref(it.owner) }

    @Test
    fun `a grace note is small, left of its note, slashed if an acciaccatura, and read just before it`() {
        val c = note(Step.C, 5, Grace(listOf(Pitch(Step.D, 5))))
        val layout = layout(score(c, note(Step.D, 5), note(Step.E, 5), note(Step.F, 5)))
        val page = layout.pages.first()
        val grace = heads(page) { it == ElementRef.GraceRef(c.id, 0, 0) }.single()
        val head = heads(page) { it == ElementRef.NoteRef(c.id, 0) }.single()
        assertEquals(GraceRoom.SCALE, grace.scale)
        assertTrue(grace.bounds.right < head.bounds.left, "left of its note")
        val owned = page.items.filterIsInstance<LineItem>().filter { it.owner == ElementRef.GraceRef(c.id, 0, 0) }
        assertTrue(owned.any { it.x1 != it.x2 && it.y1 != it.y2 }, "a slash across its stem")
        val order = layout.navigationOrder
        assertEquals(order.indexOf(ElementRef.NoteRef(c.id, 0)) - 1, order.indexOf(ElementRef.GraceRef(c.id, 0, 0)))
        assertEquals(
            "acciaccatura, D 5, before C 5, beat 1, measure 1",
            ScoreDescriber(score(c)).describe(ElementRef.GraceRef(c.id, 0, 0)),
        )
    }

    @Test
    fun `grace notes in a group are beamed, an appoggiatura unslashed, and make room for themselves`() {
        fun gap(vararg graces: Grace): Float {
            val first = note(Step.C, 5)
            val second = note(Step.C, 5, *graces)
            val page = layout(score(first, second, note(Step.C, 5), note(Step.C, 5))).pages.first()
            val a = heads(page) { it == ElementRef.NoteRef(first.id, 0) }.single().bounds
            val b = heads(page) { it == ElementRef.NoteRef(second.id, 0) }.single().bounds
            return b.left - a.right
        }
        val two = arrayOf(
            Grace(listOf(Pitch(Step.D, 5)), NoteValue.SIXTEENTH, slashed = false),
            Grace(listOf(Pitch(Step.E, 5)), NoteValue.SIXTEENTH, slashed = false),
        )
        assertTrue(gap(*two) > gap() + 2 * GraceRoom.headWidth, "room for two grace notes")
        val c = note(Step.C, 5, *two)
        val page = layout(score(c, note(Step.D, 5), note(Step.E, 5), note(Step.F, 5))).pages.first()
        val beams = page.items.filterIsInstance<LineItem>().filter {
            it.owner == ElementRef.GraceRef(c.id, 0, 0) && it.y1 == it.y2 && it.x2 > it.x1
        }
        assertEquals(2, beams.size, "a sixteenth's two beams")
        assertTrue(
            page.items.filterIsInstance<GlyphItem>().none {
                it.owner is ElementRef.GraceRef &&
                    it.glyph.name.startsWith("Flag")
            },
        )
    }
}
