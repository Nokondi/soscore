package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Ending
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

class EndingTest {
    private fun measure(i: Int, ending: List<Int>? = null, barline: Barline = Barline.REGULAR) = Measure.singleStaff(
        ElementId("m$i"),
        listOf(NoteEvent(ElementId("n$i"), listOf(Note(Pitch(Step.C, 5))), Duration.WHOLE)),
        Clef.TREBLE.takeIf { i == 0 },
        KeySignature.C_MAJOR.takeIf { i == 0 },
        TimeSignature(4, 4).takeIf { i == 0 },
    ).copy(ending = ending?.let(::Ending), endBarline = barline, startRepeat = i == 0)

    private fun score(vararg measures: Measure) =
        Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Flute", measures.toList())))

    /** |: 0 [1. 1 :| [2. 2 | 3 */
    private val endings = score(
        measure(0),
        measure(1, listOf(1), Barline.REPEAT_END),
        measure(2, listOf(2)),
        measure(3, barline = Barline.FINAL),
    )

    private fun lines(page: PageLayout, id: String) = page.items.filterIsInstance<LineItem>().filter {
        it.owner == ElementRef.EndingRef(ElementId(id))
    }

    @Test
    fun `each ending is a bracket above the staff, with its number, closed where it ends with a repeat`() {
        val page = ScoreLayouter().layout(endings).pages.first()
        val staffTop = page.systems.first().staves.first().top
        val first = lines(page, "m1")
        val second = lines(page, "m2")
        // The first: its line and both hooks; the second runs on into the music, open at its end.
        assertEquals(3, first.size)
        assertEquals(2, second.size)
        assertTrue((first + second).all { minOf(it.y1, it.y2) < staffTop }, "above the staff")
        val labels = page.items.filterIsInstance<TextItem>().filter { it.owner is ElementRef.EndingRef }.map { it.text }
        assertEquals(listOf("1.", "2."), labels)
    }

    @Test
    fun `an ending is read with its measures, after the start repeat and before the notes of its first measure`() {
        val describer = ScoreDescriber(endings)
        assertEquals("first ending, measure 2", describer.describe(ElementRef.EndingRef(ElementId("m1"))))
        val both = score(measure(0), measure(1, listOf(1, 2)), measure(2, listOf(1, 2), Barline.REPEAT_END))
        assertEquals(
            "first and second ending, measures 2 to 3",
            ScoreDescriber(both).describe(ElementRef.EndingRef(ElementId("m1"))),
        )
        val order = ScoreLayouter().layout(endings).pages.first().hitTargets.map { it.ref }
        val ending = order.indexOf(ElementRef.EndingRef(ElementId("m1")))
        val note = order.indexOf(ElementRef.NoteRef(ElementId("n1"), 0))
        assertTrue(ending in 0 until note && order.indexOf(ElementRef.NoteRef(ElementId("n0"), 0)) < ending)
    }
}
