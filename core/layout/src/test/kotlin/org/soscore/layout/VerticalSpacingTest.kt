package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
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

/** Staves, lines of music and marks are kept clear of each other, and large scores fit on the page. */
class VerticalSpacingTest {
    private var n = 0
    private fun id() = ElementId("v${n++}")
    private fun wholeNote(step: Step, octave: Int) = NoteEvent(id(), listOf(Note(Pitch(step, octave))), Duration.WHOLE)
    private fun measure(vararg pitches: Pair<Step, Int>, first: Boolean = false) = Measure.singleStaff(
        id(),
        pitches.map { (step, octave) -> wholeNote(step, octave) }.ifEmpty { listOf(wholeNote(Step.B, 4)) },
        Clef.TREBLE.takeIf { first },
        KeySignature.C_MAJOR.takeIf { first },
    ).copy(time = TimeSignature(4, 4).takeIf { first })

    private fun part(name: String, measures: List<Measure>) = Part(id(), name, measures)
    private val layouter = ScoreLayouter()
    private val options = LayoutOptions()

    @Test
    fun `staves move apart where a low note above would meet a high note below`() {
        // Four ledger lines below the upper staff, five above the lower one.
        val upper = part("Upper", listOf(measure(Step.F to 3, first = true)))
        val lower = part("Lower", listOf(measure(Step.G to 6, first = true)))
        val page = layouter.layout(Score(ScoreMetadata(), listOf(upper, lower))).pages.single()
        val (a, b) = page.systems.single().staves
        assertTrue(b.top - a.bottom > options.partGap, "wider than the usual gap: ${b.top - a.bottom}")
        val heads = page.items.filterIsInstance<GlyphItem>().filter { it.owner is ElementRef.NoteRef }
        val (low, high) = heads.sortedBy { it.y }.let { it.last() to it.first() }
        assertTrue(high.bounds.bottom < low.bounds.top, "the upper staff's note is above the lower staff's")
        assertTrue(low.bounds.top - high.bounds.bottom >= 0f)
    }

    @Test
    fun `staves with nothing outside them keep the usual gap`() {
        val upper = part("Upper", listOf(measure(first = true)))
        val lower = part("Lower", listOf(measure(first = true)))
        val page = layouter.layout(Score(ScoreMetadata(), listOf(upper, lower))).pages.single()
        val (a, b) = page.systems.single().staves
        assertEquals(options.partGap, b.top - a.bottom, 0.001f)
    }

    @Test
    fun `a line of music moves down to clear high notes in it`() {
        // Enough measures for several lines, with a very high note in a later line only.
        val measures = List(40) { i ->
            if (i == 30) measure(Step.E to 8) else measure(Step.B to 4, first = i == 0)
        }
        val page = layouter.layout(Score(ScoreMetadata(), listOf(part("Flute", measures)))).pages.first()
        val gaps = page.systems.map { it.top }.zipWithNext { a, b -> b - a }
        assertEquals(Staff.HEIGHT + options.systemGap, gaps.first(), 0.001f, "lines without it keep the usual gap")
        assertTrue(gaps.last() > gaps.first(), "the line with the high note is further down: $gaps")

        val highId = measures[30].staves[0].events[0].id
        val high = page.items.filterIsInstance<GlyphItem>()
            .single { (it.owner as? ElementRef.NoteRef)?.eventId == highId }
        // The high note sits above its own line, so the last line starting above it is the one before.
        val above = page.systems.last { it.top < high.y }
        assertTrue(high.bounds.top > above.bottom, "the high note doesn't reach the line above")
    }

    @Test
    fun `text running on into the next measure doesn't overlap text there`() {
        val words = "a long expression mark that runs on"
        val m1 = measure(first = true).copy(directions = listOf(Direction(id(), 0, DirectionContent.Text(words))))
        val m2 = measure().copy(directions = listOf(Direction(id(), 0, DirectionContent.Text("dolce"))))
        val page = layouter.layout(Score(ScoreMetadata(), listOf(part("Oboe", listOf(m1, m2))))).pages.single()
        val (long, short) = page.items.filterIsInstance<TextItem>().filter { it.style == TextStyle.ITALIC }
            .sortedBy { it.x }
        val a = long.box()
        val b = short.box()
        assertTrue(b.left < a.right, "the second mark starts under the first, which runs on")
        assertTrue(b.bottom <= a.top || a.bottom <= b.top, "stacked, not overlapping: $a and $b")
    }

    @Test
    fun `a score with too many staves for the page is drawn smaller, and fits`() {
        val parts = List(20) { part("P$it", listOf(measure(first = true))) }
        val layout = layouter.layout(Score(ScoreMetadata(), parts))
        val page = layout.pages.single()
        assertTrue(page.width > options.pageWidth, "the page measures more staff spaces: ${page.width}")
        assertEquals(options.pageHeight / options.pageWidth, page.height / page.width, 0.001f)
        val staves = page.systems.single().staves
        assertEquals(20, staves.size)
        assertTrue(staves.last().bottom < page.height, "the last staff is on the page")
    }
}
