package org.soscore.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step

/** When pedals and hairpins, measured in the score as written, end as it's played, through repeats and endings. */
class LastingTest {
    private val bar = Duration.WHOLE.ticks
    private val written = writtenStarts(List(4) { bar })

    /** Measures [indices], played one after another, each a whole bar long. */
    private fun played(vararg indices: Int) = indices.mapIndexed { k, index -> PlayedMeasure(index, k * bar, bar) }

    @Test
    fun `with no repeats it ends as written`() {
        assertEquals(bar + bar / 2, playedEnd(played(0, 1, 2), 0, bar / 2, bar, written))
    }

    @Test
    fun `a measure repeated within its span holds it the time again`() {
        // 0 |: 1 :| 2, from 0 to the end of 2: four bars as played.
        assertEquals(4 * bar, playedEnd(played(0, 1, 1, 2), 0, 0, 3 * bar, written))
    }

    @Test
    fun `a repeat going back to before it ends it there, and the next time through it runs on`() {
        // |: 0 1 :| 2, from 1 into 2: the first time it ends at the repeat; the second, at the end of 2.
        val order = played(0, 1, 0, 1, 2)
        assertEquals(2 * bar, playedEnd(order, 1, 0, 2 * bar, written))
        assertEquals(5 * bar, playedEnd(order, 3, 0, 2 * bar, written))
    }

    @Test
    fun `an ending skipped within its span is skipped, not played as time`() {
        // |: 0 [1. 1 :| [2. 2, from 0 to the end of 2: the second time through, 0 then 2, two bars.
        val order = played(0, 1, 0, 2)
        assertEquals(4 * bar, playedEnd(order, 2, 0, 3 * bar, written))
        // Into the first ending only: the second time through, it ends where 0 does, the first ending not played.
        assertEquals(3 * bar, playedEnd(order, 2, 0, 2 * bar, written))
    }

    @Test
    fun `a pedal coming up before a staccato note would stop leaves it staccato, and a longer one holds it`() {
        val q = Duration.QUARTER.ticks
        fun played(pedal: Int, mark: Articulation): TimedNote {
            val note =
                NoteEvent(ElementId("n"), listOf(Note(Pitch(Step.C, 4))), Duration.QUARTER, articulations = setOf(mark))
            val measure = Measure.singleStaff(ElementId("m"), listOf(note))
                .copy(directions = listOf(Direction(ElementId("p"), 0, DirectionContent.Pedal(pedal))))
            return Timelines.of(Score(ScoreMetadata(), listOf(Part(ElementId("part"), "Piano", listOf(measure)))))
                .notes.single()
        }
        // A staccato quarter sounds half its length: a pedal up at a quarter of it changes nothing.
        val short = played(q / 4, Articulation.STACCATO)
        assertEquals(Touch.STACCATO to q, short.touch to short.length)
        assertEquals(q / 2, MidiFiles.sounding(short))
        val shortest = played(q / 8, Articulation.STACCATISSIMO)
        assertEquals(Touch.STACCATISSIMO to q, shortest.touch to shortest.length)
        // Up after it would have stopped: held until then.
        val held = played(2 * q, Articulation.STACCATO)
        assertEquals(Touch.HELD to 2 * q, held.touch to held.length)
    }

    @Test
    fun `a pedal ending past a repeat lets its notes go at the repeat the first time`() {
        var n = 0
        fun id() = ElementId("e${n++}")
        fun m(step: Step) =
            Measure.singleStaff(id(), listOf(NoteEvent(id(), listOf(Note(Pitch(step, 4))), Duration.WHOLE)))
        val pedal = Direction(id(), 0, DirectionContent.Pedal(2 * bar))
        // |: D E :| F, the pedal down from E to the end of F.
        val measures = listOf(
            m(Step.D).copy(startRepeat = true),
            m(Step.E).copy(endBarline = Barline.REPEAT_END, directions = listOf(pedal)),
            m(Step.F),
        )
        val t = Timelines.of(Score(ScoreMetadata(), listOf(Part(id(), "Piano", measures))))
        val e = t.notes.filter { it.pitch == Pitch(Step.E, 4).midi }.sortedBy { it.start }
        assertEquals(listOf(bar to 2 * bar, 3 * bar to 5 * bar), e.map { it.start to it.start + it.length })
    }
}
