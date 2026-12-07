package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.TimeSignature

class MeasureEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    private fun range(score: Score, first: Int, last: Int, top: Int = 0, bottom: Int = top) =
        Ranges.selection(score, Ranges.range(score, first, last, top, bottom))

    private fun Score.measure(m: Int) = parts[0].measures[m]

    @Test
    fun `a range selects itself first, then every note and rest in it`() {
        val s = n.score("C5h D5h", "E5w", "F5w")
        val selection = range(s, 0, 1)
        assertIs<ElementRef.RangeRef>(selection.first())
        assertEquals(4, selection.size)
        assertEquals("measures 1 to 2, Piano", ScoreDescriber(s).describe(selection.first()))
    }

    @Test
    fun `a symbol's range starts at its measure, and extends by measures and staves`() {
        val s = n.score("C5w | C3w", "D5w | D3w", "E5w | E3w")
        val first = assertNotNull(Ranges.extended(s, setOf(ref(s.find("D5w"))), 1, 0))
        assertEquals(Span(1, 1, 0, 0), Ranges.spanOf(s, first))
        val wider = assertNotNull(Ranges.extended(s, first, 1, 1))
        assertEquals(Span(1, 2, 0, 1), Ranges.spanOf(s, wider))
        val back = assertNotNull(Ranges.extended(s, wider, -2, 0))
        assertEquals(Span(0, 1, 0, 1), Ranges.spanOf(s, back))
        assertEquals("measures 1 to 2, all staves", ScoreDescriber(s).describe(back.first()))
    }

    @Test
    fun `a length chosen for a range changes every note and rest in it that isn't that length already`() {
        val s = n.score("C5q D5q E5h", "F5e G5e r:h.")
        val result = done(LengthEdits.value(NoteValue.EIGHTH), s, range(s, 0, 1))
        assertEquals(listOf("C5e r:e D5e r:e E5e r:e r:q", "F5e G5e r:e r:e r:h"), result.score.staffText())
        assertIs<ElementRef.RangeRef>(result.selection.first())
    }

    @Test
    fun `a range keeps its measure rests, and a shortened tied note loses a tie that would reach a rest`() {
        val s = n.score("G5h~ G5h", "R")
        val result = done(LengthEdits.value(NoteValue.QUARTER), s, range(s, 0, 1))
        assertEquals(listOf("G5q r:q G5q r:q", "R"), result.score.staffText())
    }

    @Test
    fun `measures are inserted before the selection, as many as are selected`() {
        val s = n.score("C5w", "D5w", "E5w")
        val result = done(MeasureEdits.insert(), s, range(s, 1, 2))
        assertEquals(listOf("C5w", "R", "R", "D5w", "E5w"), result.score.staffText())
        assertEquals("Inserted 2 measures", result.done)
        assertEquals(Span(1, 2, 0, 0), Ranges.spanOf(result.score, result.selection))
    }

    @Test
    fun `a measure inserted at the start takes over the clef, key and time`() {
        val s = n.score("C5w", key = KeySignature(2))
        val result = done(MeasureEdits.insert(InputCursor.START), s, emptySet()).score
        assertEquals(KeySignature(2), result.measure(0).key)
        assertEquals(Clef.TREBLE, result.measure(0).staves[0].clef)
        assertEquals(null, result.measure(1).key)
        assertEquals(null, result.measure(1).time)
    }

    @Test
    fun `a measure added at the end takes over the final barline`() {
        val s = n.score("C5w", final = true)
        val result = done(MeasureEdits.append, s, emptySet()).score
        assertEquals(listOf(Barline.REGULAR, Barline.FINAL), result.parts[0].measures.map { it.endBarline })
        assertEquals(listOf("C5w", "R"), result.staffText())
    }

    @Test
    fun `deleted measures pass their key change on, and untie the note before them`() {
        val s = n.score("C5w~", "C5w", "E5w").let { score ->
            score.copy(
                parts = listOf(
                    score.parts[0].copy(
                        measures = score.parts[0].measures.mapIndexed { i, m ->
                            if (i == 1) m.copy(key = KeySignature(-1), time = TimeSignature(4, 4)) else m
                        },
                    ),
                ),
            )
        }
        val result = done(MeasureEdits.delete(), s, setOf(ref(s.find("C5w"))))
        assertEquals(listOf("C5w", "E5w"), result.score.staffText())
        assertEquals(KeySignature(-1), result.score.measure(1).key)
        // 4/4 is in force before, so the time change isn't needed.
        assertEquals(null, result.score.measure(1).time)
        assertEquals("Deleted measure 2", result.done)
        val all = assertIs<EditResult.Refused>(MeasureEdits.delete().apply(s, range(s, 0, 2)))
        assertEquals("A score needs at least one measure, so they can't all go.", all.reason)
    }

    @Test
    fun `Delete on a range clears its music to rests`() {
        val s = n.score("C5w", "D5q E5q F5h", "G5w")
        val result = done(LengthEdits.deletion(s, range(s, 1, 1)), s, range(s, 1, 1))
        assertEquals(listOf("C5w", "R", "G5w"), result.score.staffText())
        assertEquals("Cleared measure 2", result.done)
    }

    @Test
    fun `copied measures paste over the measures there, on the staves from the selected one down`() {
        val s = n.score("C5w | C3w", "D5h E5h~ | D3w", "E5w | E3w", "F5w | F3w")
        val clip = assertNotNull(Clipboard.copy(s, range(s, 0, 1, 0, 1)))
        assertEquals(2, clip.measures)
        val result = done(Clipboard.paste(clip), s, setOf(ref(s.find("F5w"))))
        // The tie out of the copied measures is left behind, and the music runs past the end into a new measure.
        assertEquals(listOf("C5w", "D5h E5h~", "E5w", "C5w", "D5h E5h"), result.score.staffText())
        assertEquals(listOf("C3w", "D3w", "E3w", "C3w", "D3w"), result.score.staffText(staff = 1))
        assertEquals("Pasted 2 measures", result.done)
        assertEquals(Span(3, 4, 0, 1), Ranges.spanOf(result.score, result.selection))
    }

    @Test
    fun `a copy pasted past the end keeps its rests, adding the measures they need`() {
        val s = n.score("C5w", "R", "D5w", "E5w")
        val clip = assertNotNull(Clipboard.copy(s, range(s, 0, 1)))
        val result = done(Clipboard.paste(clip), s, range(s, 3, 3))
        assertEquals(listOf("C5w", "R", "D5w", "C5w", "R"), result.score.staffText())
        assertEquals(Span(3, 4, 0, 0), Ranges.spanOf(result.score, result.selection))
    }

    @Test
    fun `pasted rests keep their fermatas, in tuplets and measure rests too`() {
        val s = n.score("C5h r:h", "C5e^3e r:e^3e D5e^3e E5q F5h", "R", "G5w", "A5w", "B5w")
        val rests = listOf(s.find("r:h"), s.find("r:e^3e"), s.find("R")).map { ElementRef.EventRef(it.id) }.toSet()
        val held = done(ArticulationEdits.toggle(Articulation.FERMATA, s, rests), s, rests).score
        val clip = assertNotNull(Clipboard.copy(held, range(held, 0, 2)))
        val pasted = done(Clipboard.paste(clip), held, range(held, 3, 5)).score
        val restsPasted = (3..5).flatMap { pasted.measure(it).staves[0].events.filterIsInstance<RestEvent>() }
        assertEquals(listOf("r:h", "r:e^3e", "R"), restsPasted.map { Notation.text(it) })
        assertEquals(List(3) { setOf(Articulation.FERMATA) }, restsPasted.map { it.articulations })
    }

    @Test
    fun `pasted copies get new IDs`() {
        val s = n.score("C5w", "R")
        val clip = assertNotNull(Clipboard.copy(s, range(s, 0, 0)))
        val result = done(Clipboard.paste(clip), s, range(s, 1, 1)).score
        val ids = result.parts[0].measures.flatMap { m -> m.staves[0].events.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `measures that are too short or too long are found and described`() {
        val short = n.score("C5w", "D5h", "E5w D5q")
        val problems = MeasureCheck.problems(short)
        assertEquals(listOf(-NoteValue.HALF.ticks, NoteValue.QUARTER.ticks), problems.map { it.by })
        assertEquals("Measure 2, Piano, is too short by a half.", MeasureCheck.describe(short, problems[0]))
        assertEquals("Measure 3, Piano, is too long by a quarter.", MeasureCheck.describe(short, problems[1]))
        assertEquals(emptyList(), MeasureCheck.problems(n.score("C5w", "R")))
        assertEquals(
            emptyList(),
            MeasureCheck.problems(Score(ScoreMetadata(), listOf(n.part("P", listOf("C5q"), pickup = true)))),
        )
    }
}
