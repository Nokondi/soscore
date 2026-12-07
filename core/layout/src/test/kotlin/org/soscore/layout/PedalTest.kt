package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.LineItem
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

class PedalTest {
    private val q = Duration.QUARTER.ticks
    private var n = 0
    private fun note() = NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(Step.C, 4))), Duration.QUARTER)

    private fun score(vararg pedals: Direction) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Piano",
                listOf(
                    Measure.singleStaff(
                        ElementId("m"),
                        List(4) {
                            note()
                        },
                        Clef.BASS,
                        KeySignature.C_MAJOR,
                        TimeSignature(4, 4),
                    )
                        .copy(directions = pedals.toList()),
                ),
            ),
        ),
    )

    private val page get() = ScoreLayouter().layout(score(*directions)).pages.first()
    private var directions = emptyArray<Direction>()

    private fun owned(page: PageLayout, d: Direction) = page.items.filter { it.owner == ElementRef.DirectionRef(d.id) }

    @Test
    fun `a pedal is Ped and a line below the staff, with a hook up where it comes up`() {
        val pedal = Direction(ElementId("ped"), 0, DirectionContent.Pedal(4 * q))
        directions = arrayOf(pedal)
        val items = owned(page, pedal)
        val text = items.filterIsInstance<TextItem>().single()
        assertEquals("Ped.", text.text)
        assertEquals(TextStyle.ITALIC, text.style)
        val staffBottom = page.items.filterIsInstance<LineItem>().filter {
            it.owner == null && it.y1 == it.y2
        }.maxOf { it.y1 }
        assertTrue(text.y > staffBottom, "below the staff")
        val lines = items.filterIsInstance<LineItem>()
        assertEquals(1, lines.count { it.y1 == it.y2 }, "the line")
        assertEquals(1, lines.count { it.x1 == it.x2 }, "the hook where it comes up")
    }

    @Test
    fun `without a line a pedal comes up at a star, and a change is a notch, not another Ped`() {
        val star = Direction(ElementId("star"), 0, DirectionContent.Pedal(2 * q, line = false))
        directions = arrayOf(star)
        assertEquals(listOf("Ped.", "*"), owned(page, star).filterIsInstance<TextItem>().map { it.text })
        val first = Direction(ElementId("a"), 0, DirectionContent.Pedal(2 * q))
        val second = Direction(ElementId("b"), 2 * q, DirectionContent.Pedal(2 * q))
        directions = arrayOf(first, second)
        val drawn = page
        assertEquals(emptyList(), owned(drawn, second).filterIsInstance<TextItem>(), "no Ped. at the change")
        assertTrue(
            owned(drawn, second).filterIsInstance<LineItem>().any {
                it.x1 != it.x2 && it.y1 != it.y2
            },
            "the notch",
        )
    }

    @Test
    fun `a pedal is spoken as a hairpin is, from where it goes down to where it comes up`() {
        val pedal = Direction(ElementId("ped"), q, DirectionContent.Pedal(2 * q))
        assertEquals(
            "pedal, beat 2, measure 1, to beat 4, measure 1",
            ScoreDescriber(score(pedal)).describe(ElementRef.DirectionRef(pedal.id)),
        )
    }
}
