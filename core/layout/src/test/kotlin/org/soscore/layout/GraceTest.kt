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

    @Test
    fun `each grace note has its own value's beams, and one that can't be beamed stands alone`() {
        fun drawn(vararg values: NoteValue): Pair<NoteEvent, PageLayout> {
            val graces = values.mapIndexed { i, v -> Grace(listOf(Pitch(Step.entries[1 + i], 5)), v, slashed = false) }
            val c = note(Step.C, 5, *graces.toTypedArray())
            return c to layout(score(c, note(Step.D, 5), note(Step.E, 5), note(Step.F, 5))).pages.first()
        }

        fun beams(page: PageLayout, owner: ElementRef) =
            page.items.filterIsInstance<LineItem>().filter { it.owner == owner && it.y1 == it.y2 }

        fun flags(page: PageLayout, owner: ElementRef) = page.items.filterIsInstance<GlyphItem>().filter {
            it.owner == owner && it.glyph.name.startsWith("Flag")
        }
        // An eighth then a sixteenth: one beam across both, and a short second one on the sixteenth alone.
        val (a, mixed) = drawn(NoteValue.EIGHTH, NoteValue.SIXTEENTH)
        val first = ElementRef.GraceRef(a.id, 0, 0)
        val second = ElementRef.GraceRef(a.id, 1, 0)
        assertEquals(1, beams(mixed, first).size, "the beam joining them")
        val stub = beams(mixed, second).single()
        assertTrue(stub.x2 - stub.x1 < beams(mixed, first).single().let { it.x2 - it.x1 }, "short, on the sixteenth")
        // A quarter then an eighth: no beam; the eighth has its flag, the quarter none.
        val (b, apart) = drawn(NoteValue.QUARTER, NoteValue.EIGHTH)
        assertEquals(
            emptyList(),
            beams(apart, ElementRef.GraceRef(b.id, 0, 0)) + beams(apart, ElementRef.GraceRef(b.id, 1, 0)),
        )
        assertEquals(emptyList(), flags(apart, ElementRef.GraceRef(b.id, 0, 0)))
        assertEquals(Glyph.Flag8thUp, flags(apart, ElementRef.GraceRef(b.id, 1, 0)).single().glyph)
    }

    @Test
    fun `a grace chord a second apart has its heads either side of the stem and its accidentals apart`() {
        val sharp = Pitch.SHARP
        val c = note(Step.F, 5, Grace(listOf(Pitch(Step.C, 5, sharp), Pitch(Step.D, 5, sharp))))
        val page = layout(score(c, note(Step.D, 5), note(Step.E, 5), note(Step.F, 5))).pages.first()
        val glyphs = page.items.filterIsInstance<GlyphItem>()
        fun of(k: Int, glyph: Glyph) =
            glyphs.single { it.owner == ElementRef.GraceRef(c.id, 0, k) && it.glyph == glyph }
        val (cHead, dHead) = of(0, Glyph.NoteheadBlack).bounds to of(1, Glyph.NoteheadBlack).bounds
        assertTrue(dHead.left >= cHead.right - 0.01f, "the D beside the C, not on it")
        val (cSharp, dSharp) = of(0, Glyph.AccidentalSharp).bounds to of(1, Glyph.AccidentalSharp).bounds
        assertTrue(
            cSharp.right <= dSharp.left || dSharp.right <= cSharp.left,
            "the sharps side by side, not on each other",
        )
        assertTrue(maxOf(cSharp.right, dSharp.right) <= cHead.left + 0.01f, "both left of the heads")
        val main = glyphs.single { it.owner == ElementRef.NoteRef(c.id, 0) && it.glyph == Glyph.NoteheadBlack }.bounds
        assertTrue(dHead.right < main.left, "all of it left of its note")
    }
}
