package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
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

class HairpinTest {
    private var n = 0
    private val q = Duration.QUARTER.ticks
    private fun quarters() = List(4) {
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(Step.C, 5))), Duration.QUARTER)
    }

    private fun score(count: Int, vararg directions: Pair<Int, Direction>) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Flute",
                List(count) { i ->
                    Measure.singleStaff(
                        ElementId("m$i"),
                        quarters(),
                        Clef.TREBLE.takeIf { i == 0 },
                        KeySignature.C_MAJOR.takeIf { i == 0 },
                        TimeSignature(4, 4).takeIf { i == 0 },
                    ).copy(directions = directions.filter { it.first == i }.map { it.second })
                },
            ),
        ),
    )

    private fun hairpin(id: String, offset: Int, length: Int, crescendo: Boolean = true) =
        Direction(ElementId(id), offset, DirectionContent.Hairpin(crescendo, length))

    private fun dynamic(id: String, offset: Int, mark: DynamicMark) =
        Direction(ElementId(id), offset, DirectionContent.Dynamic(mark))

    /** The lines of the hairpin [id], on each page. */
    private fun wedges(layout: ScoreLayout, id: String) = layout.pages.flatMap { page ->
        page.items.filterIsInstance<LineItem>().filter {
            (it.owner as? ElementRef.DirectionRef)?.directionId?.value ==
                id
        }
    }

    @Test
    fun `a crescendo opens from its start to its end, below the staff, between the dynamics at its ends`() {
        val s = score(
            2,
            0 to dynamic("p", 0, DynamicMark.P),
            0 to hairpin("h", 0, 4 * q),
            1 to dynamic("f", 0, DynamicMark.F),
        )
        val layout = ScoreLayouter().layout(s)
        val page = layout.pages.first()
        val (upper, lower) = wedges(layout, "h")
        // Closed at its start, open at its end.
        assertEquals(upper.y1, lower.y1, 0.001f)
        assertEquals(1f, lower.y2 - upper.y2, 0.001f)
        val staffBottom = page.systems.first().staves.first().top + Staff.HEIGHT
        assertTrue(upper.y2 > staffBottom, "below the staff")
        val p = page.items.filterIsInstance<GlyphItem>().single { it.glyph == Glyph.DynamicPiano }.bounds
        val f = page.items.filterIsInstance<GlyphItem>().single { it.glyph == Glyph.DynamicForte }.bounds
        assertTrue(
            upper.x1 > p.right && upper.x2 < f.left,
            "between ${p.right} and ${f.left}: ${upper.x1}..${upper.x2}",
        )
        // Level with the dynamics, not pushed below them.
        assertTrue(upper.y2 < p.bottom && lower.y2 > p.top)
    }

    @Test
    fun `a line's dynamics and hairpins sit on one baseline, below the lowest note under them`() {
        val s = score(
            2,
            0 to dynamic("p", 0, DynamicMark.P),
            0 to hairpin("h", 0, 4 * q),
            1 to dynamic("f", 0, DynamicMark.F),
            1 to dynamic("mp", 3 * q, DynamicMark.MP),
        ).let { score ->
            // A low A, with ledger lines, under the middle of the hairpin; the notes under the dynamics are high.
            val low = NoteEvent(ElementId("low"), listOf(Note(Pitch(Step.A, 3))), Duration.QUARTER)
            val m0 = score.parts[0].measures[0]
            val events = m0.staves[0].events.toMutableList().apply { this[2] = low }
            val measures = score.parts[0].measures.toMutableList()
            measures[0] = m0.copy(staves = listOf(m0.staves[0].copy(events = events)))
            score.copy(parts = listOf(score.parts[0].copy(measures = measures)))
        }
        val layout = ScoreLayouter().layout(s)
        val page = layout.pages.first()
        val glyphs = page.items.filterIsInstance<GlyphItem>()
        val ids = setOf("p", "f", "mp")
        val dynamics = glyphs.filter { (it.owner as? ElementRef.DirectionRef)?.directionId?.value in ids }
        assertEquals(3, dynamics.size)
        assertEquals(1, dynamics.map { it.y }.distinct().size, "one baseline: ${dynamics.map { it.y }}")
        val (upper, lower) = wedges(layout, "h")
        val middle = (upper.y1 + lower.y1) / 2
        assertEquals(dynamics.first().y - 0.55f, middle, 0.001f, "the hairpin's middle at the letters' middle")
        val lowest = page.items.filter { (it.owner as? ElementRef.NoteRef)?.eventId?.value == "low" }
            .maxOf { it.box().bottom }
        assertTrue(dynamics.all { it.bounds.top > lowest } && upper.y1 > lowest, "below the low A, at $lowest")
    }

    @Test
    fun `a hairpin over a line break is drawn on both lines, open as far as it has got`() {
        val s = score(12, 2 to hairpin("h", 0, 40 * q, crescendo = false))
        val layout = ScoreLayouter().layout(s)
        val lines = wedges(layout, "h")
        assertTrue(lines.size >= 4, "a part on each line it crosses")
        // A diminuendo, open at its start, a little less at the line's end, and less again where it starts again.
        val (upper, lower) = lines
        val openAtStart = lower.y1 - upper.y1
        val openAtBreak = lower.y2 - upper.y2
        val openOnNext = lines[3].y1 - lines[2].y1
        assertTrue(openAtStart > openAtBreak && openAtBreak >= openOnNext, "$openAtStart, $openAtBreak, $openOnNext")
    }

    @Test
    fun `a hairpin is read with where it ends, and in reading order after a dynamic where it starts`() {
        val s = score(
            2,
            0 to dynamic("p", q, DynamicMark.P),
            0 to hairpin("h", q, 4 * q),
        )
        val describer = ScoreDescriber(s)
        assertEquals(
            "crescendo hairpin, beat 2, measure 1, to beat 2, measure 2",
            describer.describe(ElementRef.DirectionRef(ElementId("h"))),
        )
        val toEnd = score(2, 0 to hairpin("h", 0, 8 * q))
        assertEquals(
            "crescendo hairpin, beat 1, measure 1, to the end of measure 2",
            ScoreDescriber(toEnd).describe(ElementRef.DirectionRef(ElementId("h"))),
        )
        val order = ScoreLayouter().layout(s).pages.first().hitTargets.map { it.ref }
        val p = order.indexOf(ElementRef.DirectionRef(ElementId("p")))
        val h = order.indexOf(ElementRef.DirectionRef(ElementId("h")))
        val second = s.parts[0].measures[0].staves[0].events[1].id
        val note = order.indexOfFirst { (it as? ElementRef.NoteRef)?.eventId == second }
        assertTrue(p < h && h < note, "$p, $h, $note")
    }
}
