package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Ending
import org.soscore.model.KeySignature
import org.soscore.model.LongScore
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Step

/**
 * Laying out a new version of a score with the same layouter reuses what hasn't changed, and gives exactly what
 * laying it out afresh would.
 */
class IncrementalLayoutTest {
    private var n = 0
    private fun id() = ElementId("edit${n++}")

    /** [score] with measure [index] of part [part] replaced by [change] of it, as an edit would. */
    private fun edit(score: Score, part: Int, index: Int, change: (Measure) -> Measure): Score {
        val p = score.parts[part]
        val measures = p.measures.toMutableList().also { it[index] = change(it[index]) }
        return score.copy(parts = score.parts.toMutableList().also { it[part] = p.copy(measures = measures) })
    }

    /** [score] with the parts' measures changed by [change], applied to each part's list. */
    private fun everyPart(score: Score, change: (List<Measure>) -> List<Measure>): Score =
        score.copy(parts = score.parts.map { it.copy(measures = change(it.measures)) })

    private fun firstNote(m: Measure, staff: Int = 0): Pair<Int, NoteEvent> =
        m.staves[staff].events.withIndex().first { it.value is NoteEvent }.let { it.index to it.value as NoteEvent }

    private fun withNote(m: Measure, staff: Int = 0, change: (NoteEvent) -> NoteEvent): Measure {
        val (i, note) = firstNote(m, staff)
        return m.withEvents(m.staves[staff].events.toMutableList().also { it[i] = change(note) }, staff)
    }

    /** Lays out each version with one layouter, checking each against a fresh layout. Returns the work done. */
    private fun check(layouter: ScoreLayouter, score: Score, what: String): Pair<Int, Int> {
        val incremental = layouter.layout(score)
        assertEquals(ScoreLayouter().layout(score), incremental, "after $what, the layout is the same as afresh")
        return layouter.lastWork
    }

    @Test
    fun `edits re-lay out only what they touch, and match a fresh layout`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 120)
        val (planned, drawn) = check(layouter, score, "the first layout")
        assertEquals(120, planned)
        assertTrue(drawn > 20, "every line is drawn the first time: $drawn")

        assertEquals(0 to 0, check(layouter, score, "nothing"), "nothing changed, nothing redone")

        score = edit(score, 0, 50) { m -> withNote(m) { it.copy(notes = listOf(Note(Pitch(Step.F, 5, 1)))) } }
        val pitch = check(layouter, score, "changing a note's pitch")
        assertEquals(1, pitch.first, "one measure planned")
        assertTrue(pitch.second in 1..2, "one line drawn, or two if the line breaks moved: $pitch")

        // The first measure sets the clef, key and time for the measures after it, which don't change with its notes.
        score = edit(score, 0, 0) { m -> withNote(m) { it.copy(notes = listOf(Note(Pitch(Step.D, 5)))) } }
        val first = check(layouter, score, "changing a note in the first measure")
        assertEquals(1, first.first, "one measure planned, not every measure after it: $first")
        assertTrue(first.second in 1..2, "one line drawn, or two if the line breaks moved: $first")

        score = edit(score, 1, 70) { m ->
            m.copy(directions = m.directions + Direction(id(), 0, DirectionContent.Dynamic(DynamicMark.PP)))
        }
        assertTrue(check(layouter, score, "adding a dynamic").second in 1..2)

        score = edit(score, 0, 40) { m ->
            withNote(m) { note -> note.copy(notes = note.notes.map { it.copy(tiedToNext = true) }) }
        }
        check(layouter, score, "adding a tie")

        score = score.copy(metadata = score.metadata.copy(title = "Renamed"))
        assertEquals(0 to 0, check(layouter, score, "changing the title"), "the title moves no music")
    }

    @Test
    fun `pages and lines an edit doesn't change are the same objects, so the screen can keep what it drew`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 120)
        val before = layouter.layout(score)
        assertTrue(before.pages.size >= 3, "enough pages to tell: ${before.pages.size}")
        val measureId = score.parts[0].measures[50].id
        val edited = before.pages.indexOfFirst { page -> page.measureIds().contains(measureId) }

        score = edit(score, 0, 50) { m -> withNote(m) { it.copy(notes = listOf(Note(Pitch(Step.F, 5, 1)))) } }
        val after = layouter.layout(score)
        for (i in before.pages.indices) {
            val same = after.pages[i] === before.pages[i]
            assertEquals(i != edited, same, "page $i is kept unless the edit is on it")
        }
        val newParts = after.pages[edited].parts.count { part -> before.pages[edited].parts.none { it === part } }
        assertTrue(newParts in 1..2, "on the edited page, only the edited line is new, or two if a break moved")

        score = score.copy(metadata = score.metadata.copy(title = "Renamed"))
        val renamed = layouter.layout(score)
        assertTrue(renamed.pages[0] !== after.pages[0], "the title's page is new")
        assertTrue(renamed.pages.drop(1).zip(after.pages.drop(1)).all { (a, b) -> a === b }, "the other pages are kept")
        val keptLines = renamed.pages[0].parts.count { part -> after.pages[0].parts.any { it === part } }
        assertEquals(after.pages[0].systems.size, keptLines, "the title's page keeps its lines of music")
    }

    private fun PageLayout.measureIds() = systems.flatMap { s -> s.measures.map { it.measureId } }

    @Test
    fun `edits that move things along still match a fresh layout`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 100, seed = 2)
        check(layouter, score, "the first layout")

        // A key change partway through: every measure after it has a new key.
        score = everyPart(score) { ms -> ms.mapIndexed { i, m -> if (i == 30) m.copy(key = KeySignature(5)) else m } }
        check(layouter, score, "a key change")

        // A busier measure: the lines may break differently.
        score = edit(score, 0, 12) { m ->
            m.withEvents(List(16) { NoteEvent(id(), listOf(Note(Pitch(Step.C, 5))), Duration.SIXTEENTH) })
        }
        check(layouter, score, "filling a measure with sixteenths")

        // Inserting and deleting measures moves every measure after them.
        score = everyPart(score) { ms ->
            val rest = ms[20].staves.map {
                it.copy(events = listOf(RestEvent(id(), Duration.WHOLE, fullMeasure = true)))
            }
            ms.take(20) + Measure(id(), rest.map { it.copy(clef = null) }) + ms.drop(20)
        }
        val inserted = check(layouter, score, "inserting a measure")
        assertTrue(inserted.first <= 3, "only the new measure and its neighbours are planned: $inserted")
        score = everyPart(score) { ms -> ms.take(5) + ms.drop(6) }
        check(layouter, score, "deleting a measure")

        score = score.copy(parts = score.parts.mapIndexed { i, p -> if (i == 0) p.copy(name = "Viola") else p })
        check(layouter, score, "renaming a part")

        score = everyPart(score) { ms -> ms.dropLast(10) }
        check(layouter, score, "cutting the last measures")
    }

    @Test
    fun `a slur across lines is redrawn on every line it reaches, wherever it changes`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 60, seed = 5)
        check(layouter, score, "the first layout")
        val systems = layouter.layout(score).pages.first().systems
        val ids = score.parts[0].measures.map { it.id }
        val from = ids.indexOf(systems[0].measures.first().measureId)
        val to = ids.indexOf(systems[2].measures.first().measureId)
        val end = firstNote(score.parts[0].measures[to]).second
        score = edit(score, 0, from) { m -> withNote(m) { it.copy(slurTo = end.id) } }
        check(layouter, score, "a slur from the first line to the third")
        // Its end moves up an octave, on the third line only: the lines it runs through keep it, the first redraws.
        score = edit(score, 0, to) { m ->
            withNote(m) { n ->
                n.copy(notes = n.notes.map { it.copy(pitch = Pitch(it.pitch.step, it.pitch.octave + 1)) })
            }
        }
        check(layouter, score, "moving a slur's end on another line")
        // Its end made a rest: the slur goes from every line.
        score = edit(score, 0, to) { m ->
            val (i, note) = firstNote(m)
            m.withEvents(m.staves[0].events.toMutableList().also { it[i] = RestEvent(note.id, note.duration) })
        }
        check(layouter, score, "removing a slur's end")
    }

    @Test
    fun `an ending across lines is redrawn on every line it reaches when its start changes`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 60, seed = 5)
        val systems = layouter.layout(score).pages.first().systems
        val ids = score.parts[0].measures.map { it.id }
        val from = ids.indexOf(systems[0].measures.last().measureId)
        val to = ids.indexOf(systems[2].measures.first().measureId)
        score =
            everyPart(score) { ms ->
                ms.mapIndexed { i, m ->
                    if (i in
                        from..to
                    ) {
                        m.copy(ending = Ending(listOf(2)))
                    } else {
                        m
                    }
                }
            }
        check(layouter, score, "an ending from the end of the first line into the third")
        // Shortened at its start: it starts on the second line now, and every line it reaches is owned by that measure.
        score = everyPart(score) { ms -> ms.mapIndexed { i, m -> if (i == from) m.copy(ending = null) else m } }
        check(layouter, score, "shortening the ending at its start")
    }

    @Test
    fun `a change at the start of a line redraws the end of the line before`() {
        val layouter = ScoreLayouter()
        var score = LongScore.create(measures = 60, seed = 3)
        check(layouter, score, "the first layout")
        val layout = layouter.layout(score)
        // The last measure of the second line, in the violin part.
        val lastId = layout.pages.first().systems[1].measures.last().measureId
        val last = score.parts[0].measures.indexOfFirst { it.id == lastId }

        // A tie from the end of the line to the first note of the next: drawn to the end of the line.
        val target = firstNote(score.parts[0].measures[last + 1]).second.notes.first().pitch
        score = edit(score, 0, last) { m ->
            val events = m.staves[0].events.dropLast(1) +
                NoteEvent(id(), listOf(Note(target, tiedToNext = true)), m.staves[0].events.last().duration)
            m.withEvents(events)
        }
        check(layouter, score, "tying the end of a line into the next")

        // The next line's first note changes pitch, so the tie has nothing to reach: a short tie instead.
        score = edit(score, 0, last + 1) { m ->
            withNote(m) { it.copy(notes = listOf(Note(Pitch(target.step, target.octave + 1)))) }
        }
        check(layouter, score, "changing the note a tie reaches across a line")

        // A clef change at the start of the next line is warned of at the end of this one.
        score = edit(score, 0, last + 1) { m -> m.withClef(Clef.BASS) }
        check(layouter, score, "a clef change at the start of a line")
    }

    @Test
    fun `a score drawn smaller still reuses its work`() {
        val layouter = ScoreLayouter()
        val parts = LongScore.create(measures = 8).parts
        var score = Score(
            LongScore.create(8).metadata,
            List(10) { parts }.flatten().mapIndexed { i, p ->
                p.copy(id = ElementId("p$i"))
            },
        )
        check(layouter, score, "the first layout")
        score = edit(score, 0, 3) { m -> withNote(m) { it.copy(notes = listOf(Note(Pitch(Step.A, 5)))) } }
        val work = check(layouter, score, "changing a note")
        assertEquals(1, work.first, "one measure planned: $work")
    }
}
