package org.soscore.playback

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.model.Barline
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.LongScore
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/** What a score sounds like, played: when each note sounds, for how long, how hard, and how fast. */
class TimelineTest {
    private var ids = 0

    private fun id() = ElementId("e${ids++}")

    private fun note(step: Step, octave: Int = 4, d: Duration = Duration.QUARTER, tied: Boolean = false) =
        NoteEvent(id(), listOf(Note(Pitch(step, octave), tied)), d)

    private fun chord(vararg steps: Step, d: Duration = Duration.QUARTER) =
        NoteEvent(id(), steps.map { Note(Pitch(it, 4)) }, d)

    private fun rest(d: Duration = Duration.QUARTER) = RestEvent(id(), d)

    private fun measure(vararg events: Event, time: TimeSignature? = null) =
        Measure.singleStaff(id(), events.toList(), time = time)

    private fun score(vararg measures: Measure) = Score(ScoreMetadata(), listOf(Part(id(), "Piano", measures.toList())))

    private val q = Duration.QUARTER.ticks

    private fun Timeline.starts() = notes.map { it.start }

    @Test
    fun `notes sound one after another, a quarter note at a time, at quarter = 120 unless marked`() {
        val t = Timelines.of(
            score(
                measure(note(Step.C), note(Step.D), note(Step.E), note(Step.F)),
                measure(note(Step.G, d = Duration.WHOLE)),
            ),
        )
        assertEquals(listOf(0, q, 2 * q, 3 * q, 4 * q), t.starts())
        assertEquals(listOf(60, 62, 64, 65, 67), t.notes.map { it.pitch })
        assertEquals(listOf(q, q, q, q, 4 * q), t.notes.map { it.length })
        // Two seconds a measure of 4/4 at 120.
        assertEquals(2_000, t.millisAt(4 * q))
        assertEquals(4_000, t.millis)
        assertEquals(4 * q, t.tickAt(2_000))
        assertEquals(listOf(PlayedMeasure(0, 0, 4 * q), PlayedMeasure(1, 4 * q, 4 * q)), t.measures)
    }

    @Test
    fun `a chord's notes start together`() {
        val t = Timelines.of(score(measure(chord(Step.C, Step.E, Step.G, d = Duration.WHOLE))))
        assertEquals(listOf(60, 64, 67), t.notes.map { it.pitch })
        assertEquals(listOf(0, 0, 0), t.starts())
    }

    @Test
    fun `tied notes sound as one, across the barline, and a tie to another pitch is let go`() {
        val t = Timelines.of(
            score(
                measure(rest(Duration.HALF), note(Step.C, d = Duration.HALF, tied = true)),
                measure(note(Step.C, d = Duration.HALF, tied = true), note(Step.D, d = Duration.HALF)),
            ),
        )
        assertEquals(listOf(60 to 4 * q, 62 to 2 * q), t.notes.map { it.pitch to it.length })
        assertEquals(listOf(2 * q, 6 * q), t.starts())
    }

    @Test
    fun `a measure rest is silent for its measure, as long as its time signature`() {
        val threeFour = TimeSignature(3, 4)
        val full = RestEvent(id(), Duration.WHOLE, fullMeasure = true)
        val t = Timelines.of(
            score(measure(full, time = threeFour), measure(note(Step.C, d = Duration(NoteValue.HALF, 1)))),
        )
        assertEquals(listOf(3 * q), t.starts())
        assertEquals(listOf(3 * q, 3 * q), t.measures.map { it.length })
    }

    @Test
    fun `a pickup lasts what it holds, and an overfull measure all it holds`() {
        val pickup = measure(note(Step.G, 3)).copy(pickup = true)
        val overfull = measure(note(Step.C, d = Duration.WHOLE), note(Step.D))
        val t = Timelines.of(score(pickup, overfull, measure(note(Step.E))))
        assertEquals(listOf(q, 5 * q, 4 * q), t.measures.map { it.length })
        assertEquals(listOf(0, q, 5 * q, 6 * q), t.starts())
    }

    @Test
    fun `a repeat is played twice, and a later one with no start goes back to just after the first`() {
        val m = List(5) { measure(note(Step.C, d = Duration.WHOLE)) }
        val repeated = Score(
            ScoreMetadata(),
            listOf(
                Part(
                    id(),
                    "Piano",
                    listOf(
                        m[0],
                        m[1].copy(startRepeat = true),
                        m[2].copy(endBarline = Barline.REPEAT_END),
                        m[3],
                        m[4].copy(endBarline = Barline.REPEAT_END),
                    ),
                ),
            ),
        )
        assertEquals(listOf(0, 1, 2, 1, 2, 3, 4, 3, 4), Timelines.of(repeated).measures.map { it.index })
        assertEquals(9, Timelines.of(repeated).notes.size)
        // With no start repeat, from the start.
        val fromStart = score(m[0], m[1].copy(endBarline = Barline.REPEAT_END), m[2])
        assertEquals(listOf(0, 1, 0, 1, 2), Timelines.of(fromStart).measures.map { it.index })
    }

    @Test
    fun `a measure is found where it's first played, or first played again after a point`() {
        val m = List(3) { measure(note(Step.C, d = Duration.WHOLE)) }
        val t = Timelines.of(score(m[0], m[1].copy(endBarline = Barline.REPEAT_END), m[2]))
        // Played 0, 1, 0, 1, 2.
        assertEquals(PlayedMeasure(1, 4 * q, 4 * q), t.firstPlayed(1))
        assertEquals(PlayedMeasure(1, 12 * q, 4 * q), t.firstPlayed(1, from = 8 * q))
        assertEquals(PlayedMeasure(2, 16 * q, 4 * q), t.firstPlayed(2))
        assertNull(t.firstPlayed(0, from = 9 * q))
        assertNull(t.firstPlayed(7))
    }

    @Test
    fun `played until a point, what's later is left out and what goes past it cut short`() {
        val t = Timelines.of(
            score(
                measure(note(Step.C), note(Step.D), note(Step.E, d = Duration.HALF)),
                measure(note(Step.G, d = Duration.WHOLE)),
            ),
        )
        val cut = t.until(3 * q)
        assertEquals(listOf(0, q, 2 * q), cut.starts())
        assertEquals(listOf(q, q, q), cut.notes.map { it.length })
        assertEquals(listOf(PlayedMeasure(0, 0, 3 * q)), cut.measures)
        assertEquals(3 * q, cut.length)
        assertEquals(t.tempos, cut.tempos)
        // At a barline, the measure before is whole.
        assertEquals(listOf(PlayedMeasure(0, 0, 4 * q)), t.until(4 * q).measures)
    }

    @Test
    fun `notes are played as hard as the latest dynamic, mf before any`() {
        val m = measure(note(Step.C), note(Step.D), note(Step.E), note(Step.F))
            .copy(directions = listOf(Direction(id(), 2 * q, DirectionContent.Dynamic(DynamicMark.P))))
        val t = Timelines.of(score(m, measure(note(Step.G, d = Duration.WHOLE))))
        assertEquals(listOf(80, 80, 49, 49, 49), t.notes.map { it.velocity })
    }

    @Test
    fun `a metronome mark sets the speed, in quarter notes, and tempo words are looked up`() {
        val dotted = DirectionContent.Tempo(beat = Duration(NoteValue.QUARTER, 1), perMinute = 60)
        assertEquals(90.0, Tempos.speedOf(dotted))
        assertEquals(132.0, Tempos.speedOf(DirectionContent.Tempo("Allegro")))
        assertEquals(116.0, Tempos.speedOf(DirectionContent.Tempo("Allegretto grazioso")))
        assertEquals(70.0, Tempos.speedOf(DirectionContent.Tempo("Molto adagio")))
        assertNull(Tempos.speedOf(DirectionContent.Tempo("a tempo")))
    }

    @Test
    fun `the tempo changes where it's marked, and time follows it`() {
        val sixty = DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = 60)
        val slow = measure(note(Step.C, d = Duration.WHOLE)).copy(directions = listOf(Direction(id(), 0, sixty)))
        val fast = measure(note(Step.D, d = Duration.WHOLE))
            .copy(directions = listOf(Direction(id(), 0, DirectionContent.Tempo("Presto"))))
        val t = Timelines.of(score(slow, fast))
        assertEquals(listOf(TempoChange(0, 60.0), TempoChange(4 * q, 176.0)), t.tempos)
        // Four seconds of 4/4 at 60, then a measure at 176.
        assertEquals(4_000, t.millisAt(4 * q))
        assertEquals(4_000 + Math.round(4 * 60_000.0 / 176), t.millis)
        assertEquals(4 * q, t.tickAt(4_000))
        assertEquals(PlayedMeasure(1, 4 * q, 4 * q), t.measureAt(t.tickAt(5_000)))
    }

    @Test
    fun `every part's measures start together, and each part's notes are its own`() {
        val violin = Part(id(), "Violin", listOf(measure(note(Step.E, 5, Duration.HALF)), measure(note(Step.F, 5))))
        val piano = Part(
            id(),
            "Piano",
            listOf(
                Measure(
                    id(),
                    listOf(
                        StaffMeasure(listOf(note(Step.C, d = Duration.WHOLE))),
                        StaffMeasure(listOf(note(Step.C, 3, Duration.WHOLE))),
                    ),
                ),
                Measure(id(), listOf(StaffMeasure(listOf(note(Step.D))), StaffMeasure(listOf(rest())))),
            ),
            staves = 2,
        )
        val t = Timelines.of(Score(ScoreMetadata(), listOf(violin, piano)))
        assertEquals(
            listOf(Triple(0, 0, 76), Triple(1, 0, 48), Triple(1, 0, 60), Triple(0, 4 * q, 77), Triple(1, 4 * q, 62)),
            t.notes.map { Triple(it.part, it.start, it.pitch) },
        )
        // The violin's half-full first measure doesn't move the second's start.
        assertEquals(listOf(0, 4 * q), t.measures.map { it.start })
        assertEquals(listOf(0, 1, 0, 0, 0), t.notes.map { it.staff })
    }

    @Test
    fun `the 50-page score plays through in order, each note within its measure, in good time`() {
        val score = LongScore.create()
        val started = System.nanoTime()
        val t = Timelines.of(score)
        val millis = (System.nanoTime() - started) / 1_000_000
        // Measures follow one another with no gaps, repeats included.
        assertTrue(t.measures.zipWithNext().all { (a, b) -> b.start == a.end })
        assertTrue(t.measures.size > score.parts[0].measures.size, "repeats are played")
        // Every note starts within a measure and sounds for a while.
        assertTrue(t.notes.all { it.length > 0 && t.measureAt(it.start) != null })
        assertTrue(t.notes.map { it.start }.zipWithNext().all { (a, b) -> a <= b }, "in time order")
        assertTrue(millis < MAX_MILLIS, "took $millis ms")
    }

    private companion object {
        /** Long enough on a slow machine; it's made each time playing starts. */
        const val MAX_MILLIS = 2_000
    }
}
