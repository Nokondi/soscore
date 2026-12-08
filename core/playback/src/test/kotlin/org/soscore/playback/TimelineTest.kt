package org.soscore.playback

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Ending
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.Grace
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
import org.soscore.model.Tuplet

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
    fun `a triplet's notes share the time of two, evenly`() {
        val triplet = Duration(NoteValue.EIGHTH, tuplet = Tuplet.triplet(NoteValue.EIGHTH))
        val t = Timelines.of(
            score(
                measure(
                    note(Step.C, d = triplet),
                    note(Step.D, d = triplet),
                    note(Step.E, d = triplet),
                    note(Step.F, d = Duration(NoteValue.HALF, 1)),
                ),
            ),
        )
        assertEquals(listOf(0, q / 3, 2 * q / 3, q), t.starts())
        assertEquals(listOf(q / 3, q / 3, q / 3, 3 * q), t.notes.map { it.length })
        // At quarter = 120, a triplet eighth is a sixth of a second.
        assertEquals(167, t.millisAt(q / 3))
    }

    @Test
    fun `notes under a slur are played legato, up to the note it ends on`() {
        val f = note(Step.F)
        val e = note(Step.E)
        val d = note(Step.D)
        val c = note(Step.C).copy(slurTo = e.id)
        val t = Timelines.of(score(measure(c, d, e, f)))
        assertEquals(listOf(true, true, false, false), t.notes.map { it.touch == Touch.HELD })
    }

    @Test
    fun `staccato shortens a note, tenuto holds it, and accents and marcato play it louder`() {
        fun marked(step: Step, vararg marks: Articulation) = note(step).copy(articulations = marks.toSet())
        val f = note(Step.F)
        // Under a slur, a staccato note is still short.
        val c = marked(Step.C, Articulation.STACCATO, Articulation.ACCENT).copy(slurTo = f.id)
        val t = Timelines.of(
            score(
                measure(
                    c,
                    marked(Step.D, Articulation.STACCATISSIMO, Articulation.MARCATO),
                    marked(Step.E, Articulation.TENUTO),
                    f,
                ),
            ),
        )
        assertEquals(listOf(Touch.STACCATO, Touch.STACCATISSIMO, Touch.HELD, Touch.NORMAL), t.notes.map { it.touch })
        val mf = Dynamics.LEVELS.getValue(DynamicMark.MF)
        assertEquals(listOf(mf + Timelines.ACCENT, mf + Timelines.MARCATO, mf, mf), t.notes.map { it.velocity })
    }

    @Test
    fun `a fermata holds its note or rest twice as long, in every part, then the tempo goes on as before`() {
        val held = note(Step.E).copy(articulations = setOf(Articulation.FERMATA))
        val t = Timelines.of(score(measure(note(Step.C), note(Step.D), held, note(Step.F))))
        // The ticks are as written; the time stretches.
        assertEquals(listOf(0, q, 2 * q, 3 * q), t.starts())
        assertEquals(listOf(TempoChange(0, 120.0), TempoChange(2 * q, 60.0), TempoChange(3 * q, 120.0)), t.tempos)
        assertEquals(2_500, t.millisAt(4 * q))
        val rest = RestEvent(id(), Duration.WHOLE, fullMeasure = true, articulations = setOf(Articulation.FERMATA))
        val measureRest = Timelines.of(score(measure(rest), measure(note(Step.C, d = Duration.WHOLE))))
        assertEquals(4_000, measureRest.millisAt(4 * q), "a whole measure's rest held")
    }

    @Test
    fun `first and second endings are each played the time through they're for`() {
        fun m(ending: List<Int>? = null) =
            measure(note(Step.C, d = Duration.WHOLE)).copy(ending = ending?.let(::Ending))
        // |: 0 [1. 1 :| [2. 2 | 3: 0 1 0 2 3.
        val two =
            score(m().copy(startRepeat = true), m(listOf(1)).copy(endBarline = Barline.REPEAT_END), m(listOf(2)), m())
        assertEquals(listOf(0, 1, 0, 2, 3), Timelines.order(two))
        // |: 0 [1, 2. 1 :| [3. 2: three times through, the first ending twice.
        val three = score(m(), m(listOf(1, 2)).copy(endBarline = Barline.REPEAT_END), m(listOf(3)))
        assertEquals(listOf(0, 1, 0, 1, 0, 2), Timelines.order(three))
        // |: 0 [1. 1 :| [2. 2 :| [3. 3.
        val each = score(
            m(),
            m(listOf(1)).copy(endBarline = Barline.REPEAT_END),
            m(listOf(2)).copy(endBarline = Barline.REPEAT_END),
            m(listOf(3)),
        )
        assertEquals(listOf(0, 1, 0, 2, 0, 3), Timelines.order(each))
        // Played alone, a second ending is played as the second time through.
        assertEquals(listOf(2, 3), Timelines.order(two, 2..3))
        // |: 0 [1. 1 :| [2. 2 | 3 4 :|: past the endings, a later end repeat goes back to just after them.
        val after = score(
            m().copy(startRepeat = true),
            m(listOf(1)).copy(endBarline = Barline.REPEAT_END),
            m(listOf(2)),
            m(),
            m().copy(endBarline = Barline.REPEAT_END),
        )
        assertEquals(listOf(0, 1, 0, 2, 3, 4, 3, 4), Timelines.order(after))
        assertEquals(listOf(3, 4, 3, 4), Timelines.order(after, 3..4))
        val t = Timelines.of(two)
        assertEquals(listOf(0, 1, 0, 2, 3), t.measures.map { it.index })
    }

    @Test
    fun `an arpeggio's notes start one after another, upwards unless rolled down, and end together`() {
        val step = Timelines.ARPEGGIO_STEP
        val up = chord(Step.C, Step.E, Step.G, d = Duration.HALF).copy(arpeggio = Arpeggio.PLAIN)
        val down = chord(Step.C, Step.E, Step.G, d = Duration.HALF).copy(arpeggio = Arpeggio.DOWN)
        val t = Timelines.of(score(measure(up, down)))
        val (first, second) = t.notes.partition { it.start < 2 * q }
        assertEquals(
            listOf(60 to 0, 64 to step, 67 to 2 * step),
            first.sortedBy {
                it.start
            }.map { it.pitch to it.start },
        )
        assertEquals(
            listOf(67 to 2 * q, 64 to 2 * q + step, 60 to 2 * q + 2 * step),
            second.sortedBy { it.start }.map { it.pitch to it.start },
        )
        assertTrue(
            t.notes.all {
                it.start + it.length == (
                    if (it.start <
                        2 * q
                    ) {
                        2 * q
                    } else {
                        4 * q
                    }
                    )
            },
            "they end together",
        )
    }

    @Test
    fun `a glissando passes the key's scale notes in its note's second half, and a slide every semitone`() {
        val glissando = note(Step.C, d = Duration.HALF).copy(glide = Glide.GLISSANDO)
        val slide = note(Step.G, d = Duration.QUARTER).copy(glide = Glide.SLIDE)
        val t = Timelines.of(score(measure(glissando, slide, note(Step.B))))
        val played = t.notes.sortedBy { it.start }.map { it.pitch to it.start }
        // The half note's second half shared by D, E and F; the quarter's by G sharp, A and B flat.
        val third = q / 3
        val sixth = q / 6
        assertEquals(
            listOf(60 to 0, 62 to q, 64 to q + third, 65 to q + 2 * third, 67 to 2 * q) +
                listOf(68 to 2 * q + 3 * sixth, 69 to 2 * q + 4 * sixth, 70 to 2 * q + 5 * sixth, 71 to 3 * q),
            played,
        )
        assertEquals(q, t.notes.first { it.pitch == 60 }.length, "C sounds its first half")
    }

    @Test
    fun `an acciaccatura is played on the beat, briefly, and an appoggiatura takes half its note`() {
        val crushed = note(Step.C, d = Duration.HALF).copy(graces = listOf(Grace(listOf(Pitch(Step.D, 4)))))
        val leaning = note(Step.E, d = Duration.HALF)
            .copy(graces = listOf(Grace(listOf(Pitch(Step.F, 4)), slashed = false)))
        val t = Timelines.of(score(measure(crushed, leaning)))
        val a = Timelines.ACCIACCATURA
        assertEquals(
            listOf(Triple(62, 0, a), Triple(60, a, 2 * q - a), Triple(65, 2 * q, q), Triple(64, 3 * q, q)),
            t.notes.sortedBy { it.start }.map { Triple(it.pitch, it.start, it.length) },
        )
    }

    @Test
    fun `a short rolled chord after grace notes is rolled in the time they leave`() {
        val d = Duration.SIXTEENTH
        val graces = listOf(Grace(listOf(Pitch(Step.B, 3)), slashed = false))
        val rolled = chord(Step.C, Step.E, Step.G, d = d).copy(arpeggio = Arpeggio.PLAIN, graces = graces)
        val t = Timelines.of(score(measure(rolled)))
        val chordNotes = t.notes.filter { it.pitch != 59 }
        assertEquals(listOf(60, 64, 67), chordNotes.sortedBy { it.start }.map { it.pitch }, "still rolled upwards")
        assertTrue(chordNotes.all { it.length > 0 }, "no note ends before it starts: $chordNotes")
        assertTrue(
            chordNotes.all { it.start >= d.ticks / 2 && it.start + it.length == d.ticks },
            "after the grace, ending together",
        )
    }

    @Test
    fun `notes played while the pedal is down sound on until it comes up, or until played again`() {
        val pedal = Direction(id(), 0, DirectionContent.Pedal(3 * q))
        val m = measure(note(Step.C), note(Step.E), note(Step.C), note(Step.G)).copy(directions = listOf(pedal))
        val t = Timelines.of(score(m))
        assertEquals(
            listOf(Triple(60, 0, 2 * q), Triple(64, q, 2 * q), Triple(60, 2 * q, q)),
            t.notes.filter { it.start < 3 * q }.sortedBy { it.start }.map { Triple(it.pitch, it.start, it.length) },
        )
        assertEquals(
            Triple(3 * q, q, Touch.NORMAL),
            t.notes.single {
                it.pitch == 67
            }.let { Triple(it.start, it.length, it.touch) },
            "after it comes up, as usual",
        )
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

    /** The measures, by index, that playing [first] to [last] of [score] alone plays, and when the first starts. */
    private fun range(score: Score, first: Int, last: Int): Pair<List<Int>, Int?> {
        val played = Timelines.range(score, Timelines.of(score), first, last)
        return played.map { it.index } to played.firstOrNull()?.start
    }

    @Test
    fun `a range plays the repeats within it, but none that go back to before it, and nothing after it`() {
        val m = List(5) { measure(note(Step.C, d = Duration.WHOLE)) }
        // |: 0 1 :| 2
        val twoBars = score(m[0].copy(startRepeat = true), m[1].copy(endBarline = Barline.REPEAT_END), m[2])
        assertEquals(listOf(0, 1, 0, 1) to 0, range(twoBars, 0, 1))
        assertEquals(listOf(0, 1, 0, 1, 2) to 0, range(twoBars, 0, 2))
        // The repeat goes back to before the range: not taken. Measure 1 the second time it's played, then 2.
        assertEquals(listOf(1, 2) to 12 * q, range(twoBars, 1, 2))
        assertEquals(listOf(1) to 4 * q, range(twoBars, 1, 1))
        assertEquals(listOf(2) to 16 * q, range(twoBars, 2, 2))
        // |: 0 1 2 :|, played to its middle: the repeat is after the range.
        val threeBars = score(m[0].copy(startRepeat = true), m[1], m[2].copy(endBarline = Barline.REPEAT_END))
        assertEquals(listOf(0, 1) to 0, range(threeBars, 0, 1))
        // 0 |: 1 2 :| 3 |: 4 :|, played 0 1 2 1 2 3 4 4: a range across both repeats takes both.
        val twoRepeats = score(
            m[0],
            m[1].copy(startRepeat = true),
            m[2].copy(endBarline = Barline.REPEAT_END),
            m[3],
            m[4].copy(startRepeat = true, endBarline = Barline.REPEAT_END),
        )
        assertEquals(listOf(1, 2, 1, 2, 3, 4, 4) to 4 * q, range(twoRepeats, 1, 4))
        assertEquals(listOf(2, 3, 4, 4) to 16 * q, range(twoRepeats, 2, 4))
        // No start repeat: the end repeat goes back to the score's start, so a range from there takes it.
        val fromStart = score(m[0], m[1].copy(endBarline = Barline.REPEAT_END), m[2])
        assertEquals(listOf(0, 1, 0, 1) to 0, range(fromStart, 0, 1))
        assertEquals(listOf(1, 2) to 12 * q, range(fromStart, 1, 2))
        // Without repeats, the measures in turn; and a measure that isn't there, nothing.
        assertEquals(listOf(0, 1, 2) to 0, range(score(m[0], m[1], m[2]), 0, 2))
        assertEquals(emptyList<Int>() to null, range(score(m[0]), 3, 4))
        // The whole score's order is as before.
        assertEquals(listOf(0, 1, 2, 1, 2, 3, 4, 4), Timelines.of(twoRepeats).measures.map { it.index })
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
    fun `a hairpin goes from the level where it starts to the dynamic at its end, note by note`() {
        fun d(offset: Int, content: DirectionContent) = Direction(id(), offset, content)
        // p, a crescendo over four quarters, f on the next measure's first note.
        val m1 = measure(note(Step.C), note(Step.D), note(Step.E), note(Step.F))
            .copy(
                directions = listOf(
                    d(0, DirectionContent.Dynamic(DynamicMark.P)),
                    d(0, DirectionContent.Hairpin(true, 4 * q)),
                ),
            )
        val m2 = measure(note(Step.G, d = Duration.WHOLE))
            .copy(directions = listOf(d(0, DirectionContent.Dynamic(DynamicMark.F))))
        val p = 49
        val f = 96
        assertEquals(
            listOf(p, p + (f - p) / 4, p + (f - p) / 2, p + 3 * (f - p) / 4, f),
            Timelines.of(score(m1, m2)).notes.map { it.velocity },
        )
        // f an eighth after the crescendo ends: the note between is at f already, not back at p.
        val soon = measure(
            note(Step.C),
            note(Step.D),
            note(Step.E),
            note(Step.F, d = Duration.EIGHTH),
            note(Step.G, d = Duration.EIGHTH),
        ).copy(
            directions = listOf(
                d(0, DirectionContent.Dynamic(DynamicMark.P)),
                d(0, DirectionContent.Hairpin(true, 3 * q)),
                d(3 * q + q / 2, DirectionContent.Dynamic(DynamicMark.F)),
            ),
        )
        assertEquals(
            listOf(p, p + (f - p) / 3, p + 2 * (f - p) / 3, f, f),
            Timelines.of(score(soon)).notes.map { it.velocity },
        )
        // With no dynamic at its end, a diminuendo goes a level down, and stays there.
        val alone = measure(note(Step.C, d = Duration.HALF), note(Step.D, d = Duration.HALF))
            .copy(directions = listOf(d(0, DirectionContent.Hairpin(false, 2 * q))))
        val mf = Dynamics.LEVELS.getValue(DynamicMark.MF)
        assertEquals(
            listOf(mf, mf - Dynamics.HAIRPIN_STEP),
            Timelines.of(score(alone)).notes.map { it.velocity },
        )
    }

    @Test
    fun `sforzando accents its note alone, and fortepiano is loud then at once soft`() {
        fun marked(offset: Int, mark: DynamicMark) = Direction(id(), offset, DirectionContent.Dynamic(mark))
        val m = measure(note(Step.C), note(Step.D), note(Step.E), note(Step.F))
            .copy(
                directions = listOf(
                    marked(0, DynamicMark.P),
                    marked(q, DynamicMark.SFZ),
                    marked(3 * q, DynamicMark.FP),
                ),
            )
        val t = Timelines.of(score(m, measure(note(Step.G, d = Duration.WHOLE))))
        assertEquals(listOf(49, 49 + 32, 49, 96, 49), t.notes.map { it.velocity })
    }

    @Test
    fun `going back for a repeat, the dynamic is again what it was there the first time`() {
        fun whole(vararg marks: DynamicMark) = measure(note(Step.C, d = Duration.WHOLE))
            .copy(directions = marks.map { Direction(id(), 0, DirectionContent.Dynamic(it)) })
        // p before the repeat, f in its last measure: played 0 1 2 1 2 3, the second 1 at p again.
        val inherited = score(
            whole(DynamicMark.P),
            whole().copy(startRepeat = true),
            whole(DynamicMark.F).copy(endBarline = Barline.REPEAT_END),
            whole(),
        )
        assertEquals(listOf(49, 49, 96, 49, 96, 96), Timelines.of(inherited).notes.map { it.velocity })
        // A mark where the repeat starts is played again itself; with none before, mf.
        val marked = score(
            whole(DynamicMark.P),
            whole(DynamicMark.PP).copy(startRepeat = true),
            whole(DynamicMark.FF).copy(endBarline = Barline.REPEAT_END),
        )
        assertEquals(listOf(49, 33, 112, 33, 112), Timelines.of(marked).notes.map { it.velocity })
        val unmarked = score(whole(), whole(DynamicMark.F).copy(endBarline = Barline.REPEAT_END))
        assertEquals(listOf(80, 96, 80, 96), Timelines.of(unmarked).notes.map { it.velocity })
        // A crescendo before the repeat, with no dynamic at its end, takes p a level up: the repeat starts there again.
        val crescendo = Direction(id(), 0, DirectionContent.Hairpin(true, 4 * q))
        val swelled = score(
            whole(DynamicMark.P).let { it.copy(directions = it.directions + crescendo) },
            whole().copy(startRepeat = true),
            whole().copy(endBarline = Barline.REPEAT_END),
        )
        val up = 49 + Dynamics.HAIRPIN_STEP
        assertEquals(listOf(49, up, up, up, up), Timelines.of(swelled).notes.map { it.velocity })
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
    fun `going back for a repeat, the tempo is again what it was there the first time`() {
        fun at(offset: Int, perMinute: Int) =
            Direction(id(), offset, DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = perMinute))
        fun whole(vararg marks: Direction) = measure(note(Step.C, d = Duration.WHOLE)).copy(directions = marks.toList())
        // Quarter = 80 before the repeat, 132 near its end: played 0 1 2 1 2 3.
        val inherited = score(
            whole(at(0, 80)),
            whole().copy(startRepeat = true),
            whole(at(2 * q, 132)).copy(endBarline = Barline.REPEAT_END),
            whole(),
        )
        assertEquals(
            listOf(
                TempoChange(0, 80.0),
                TempoChange(10 * q, 132.0),
                TempoChange(12 * q, 80.0),
                TempoChange(18 * q, 132.0),
            ),
            Timelines.of(inherited).tempos,
        )
        // A mark where the repeat starts is played again itself.
        val marked = score(
            whole(at(0, 80)),
            whole(at(0, 100)).copy(startRepeat = true),
            whole(at(2 * q, 132)).copy(endBarline = Barline.REPEAT_END),
        )
        assertEquals(
            listOf(80.0, 100.0, 132.0, 100.0, 132.0),
            Timelines.of(marked).tempos.map { it.quarterPerMinute },
        )
        // With no mark before it, the repeat starts again at quarter = 120.
        val unmarked = score(whole(), whole(at(0, 60)).copy(endBarline = Barline.REPEAT_END))
        assertEquals(
            listOf(
                TempoChange(0, 120.0),
                TempoChange(4 * q, 60.0),
                TempoChange(8 * q, 120.0),
                TempoChange(12 * q, 60.0),
            ),
            Timelines.of(unmarked).tempos,
        )
        // Without repeats, nothing is added.
        assertEquals(
            listOf(80.0, 132.0),
            Timelines.of(score(whole(at(0, 80)), whole(at(0, 132)))).tempos.map {
                it.quarterPerMinute
            },
        )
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
