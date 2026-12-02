package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.TimeSignature

class MarkEditsTest {
    private val n = Notation()
    private val quarter = NoteValue.QUARTER.ticks
    private val threeFour = TimeSignature(3, 4)
    private val forte = DirectionContent.Dynamic(DynamicMark.F)

    private fun ref(e: Event): ElementRef =
        if (e is NoteEvent) ElementRef.NoteRef(e.id, 0) else ElementRef.EventRef(e.id)

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef> = emptySet()): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    private fun refused(edit: Edit, score: Score, selection: Set<ElementRef> = emptySet()): String =
        assertIs<EditResult.Refused>(edit.apply(score, selection, IdSource.counting())).reason

    private fun cursor(measure: Int, tick: Int = 0, staff: Int = 0) = InputCursor(0, staff, measure, tick, MIDDLE_LINE)

    private fun Score.measure(m: Int) = parts[0].measures[m]

    @Test
    fun `a time signature change rebars the music after it, tying over the new barlines`() {
        val s = n.score("C5q D5q E5q F5q", "G5w")
        val result = done(MarkEdits.time(threeFour, cursor(0)), s)
        assertEquals(listOf("C5q D5q E5q", "F5q G5h~", "G5h r:q"), result.score.staffText())
        assertEquals(threeFour, result.score.measure(0).time)
        assertEquals("Changed the time signature. 1 measure added", result.done)
        val id = result.score.measure(0).id
        assertEquals(setOf(ElementRef.AttributeRef(id, AttributeKind.TIME)), result.selection)
    }

    @Test
    fun `empty measures after the music stay, and their measure rests fill the new length`() {
        val s = n.score("C5w", "R", "R")
        val result = done(MarkEdits.time(TimeSignature(2, 4), cursor(0)), s)
        assertEquals(listOf("C5h~", "C5h", "R", "R"), result.score.staffText())
    }

    @Test
    fun `rebarring stops at the next time signature`() {
        val s = n.score("C5w", "D5w", "E5h F5h").let { score ->
            val m = score.parts[0].measures
            score.copy(
                parts = listOf(
                    score.parts[0].copy(
                        measures = m.mapIndexed { i, x ->
                            if (i ==
                                2
                            ) {
                                x.copy(time = TimeSignature(4, 4))
                            } else {
                                x
                            }
                        },
                    ),
                ),
            )
        }
        val result = done(MarkEdits.time(TimeSignature(2, 2), cursor(1)), s)
        assertEquals(listOf("C5w", "D5w", "E5h F5h"), result.score.staffText())
        // 2/2 then 4/4 again: the change back is still one, so it stays.
        assertEquals(TimeSignature(4, 4), result.score.measure(2).time)
        assertEquals(TimeSignature(2, 2), result.score.measure(1).time)
    }

    @Test
    fun `removing a time change rebars to the time before it`() {
        val three = done(MarkEdits.time(threeFour, cursor(1)), n.score("C5w", "D5q E5q F5q G5q")).score
        assertEquals(listOf("C5w", "D5q E5q F5q", "G5q r:q r:q"), three.staffText())
        val timeRef = ElementRef.AttributeRef(three.measure(1).id, AttributeKind.TIME)
        val removed = done(LengthEdits.deletion(three, setOf(timeRef)), three, setOf(timeRef))
        // It takes back the measure the change added.
        assertEquals(listOf("C5w", "D5q E5q F5q G5q"), removed.score.staffText())
        assertNull(removed.score.measure(1).time)
        assertEquals("Removed the time change. 1 measure fewer", removed.done)
    }

    @Test
    fun `dynamics move with the music when it's rebarred`() {
        val s = n.score("C5w", "D5w").let { score ->
            val m = score.parts[0].measures
            val f = Direction(ElementId("f"), 0, forte)
            score.copy(
                parts = listOf(
                    score.parts[0].copy(
                        measures = m.mapIndexed { i, x ->
                            if (i ==
                                1
                            ) {
                                x.copy(directions = listOf(f))
                            } else {
                                x
                            }
                        },
                    ),
                ),
            )
        }
        val result = done(MarkEdits.time(threeFour, cursor(0)), s).score
        // Beat 5 of the music is beat 2 of the second 3/4 measure.
        assertEquals(listOf(quarter), result.measure(1).directions.map { it.offset })
    }

    @Test
    fun `the same time signature again is refused`() {
        assertEquals(
            "It's already in 4 over 4 here.",
            refused(MarkEdits.time(TimeSignature(4, 4), cursor(0)), n.score("C5w")),
        )
    }

    @Test
    fun `a clef change goes at the start of the measure, and the clef before it again removes it`() {
        val s = n.score("C5w", "D5w", "E5w")
        val bass = done(MarkEdits.clef(Clef.BASS, cursor(1, quarter)), s).score
        assertEquals(listOf(Clef.TREBLE, Clef.BASS, null), bass.parts[0].measures.map { it.staves[0].clef })
        // The notes keep their pitches.
        assertEquals(s.staffText(), bass.staffText())
        val back = done(MarkEdits.clef(Clef.TREBLE, cursor(1)), bass)
        assertEquals(listOf(Clef.TREBLE, null, null), back.score.parts[0].measures.map { it.staves[0].clef })
        assertEquals("Removed the clef change", back.done)
        assertEquals("It's already a treble clef here.", refused(MarkEdits.clef(Clef.TREBLE, cursor(2)), s))
    }

    @Test
    fun `a clef goes on the selected note's staff in Edit mode`() {
        val s = n.score("C5w | C3w", "D5w | D3w")
        val d3 = s.find("D3w")
        val result = done(MarkEdits.clef(Clef.TREBLE, null), s, setOf(ref(d3)))
        assertEquals(listOf(null, Clef.TREBLE), result.score.measure(1).staves.map { it.clef })
        assertEquals(
            setOf(ElementRef.AttributeRef(s.measure(1).id, AttributeKind.CLEF, staff = 1)),
            result.selection,
        )
    }

    @Test
    fun `a key change applies to every part, and a later change to the same key goes`() {
        val a = n.part("Flute", listOf("C5w", "D5w", "E5w"))
        val b = n.part("Oboe", listOf("C5w", "D5w", "E5w"))
        val withLater = Score(n.score("C5w").metadata, listOf(a, b)).let { score ->
            score.copy(
                parts = score.parts.map { p ->
                    p.copy(
                        measures = p.measures.mapIndexed { i, m ->
                            if (i ==
                                2
                            ) {
                                m.copy(key = KeySignature(2))
                            } else {
                                m
                            }
                        },
                    )
                },
            )
        }
        val result = done(MarkEdits.key(KeySignature(2), cursor(1)), withLater).score
        for (p in result.parts) {
            assertEquals(
                listOf(KeySignature.C_MAJOR, KeySignature(2), null),
                p.measures.map {
                    it.key
                },
            )
        }
    }

    @Test
    fun `the first measure's clef can be changed but not removed`() {
        val s = n.score("C5w")
        val clef = ElementRef.AttributeRef(s.measure(0).id, AttributeKind.CLEF)
        assertEquals(
            "The first measure's clef can be changed, but not removed.",
            refused(MarkEdits.remove, s, setOf(clef)),
        )
        assertEquals(emptyList(), MarkEdits.available(s, setOf(clef)))
    }

    @Test
    fun `a barline from a cursor at the start of a measure goes at the end of the one before`() {
        val s = n.score("C5w", "D5w", "E5w")
        val result = done(MarkEdits.barline(Barline.DOUBLE, cursor(1)), s).score
        assertEquals(
            listOf(Barline.DOUBLE, Barline.REGULAR, Barline.REGULAR),
            result.parts[0].measures.map {
                it.endBarline
            },
        )
        val repeat = done(MarkEdits.startRepeat(cursor(1)), s)
        assertEquals(setOf(ElementRef.BarlineRef(s.measure(1).id, start = true)), repeat.selection)
        val removed = done(MarkEdits.remove, repeat.score, repeat.selection)
        assertEquals(false, removed.score.measure(1).startRepeat)
    }

    @Test
    fun `a dynamic goes at the cursor, and replaces one of its kind there`() {
        val s = n.score("C5q D5q E5h")
        val added = done(MarkEdits.direction(forte, cursor(0, quarter)), s)
        val f = added.score.measure(0).directions.single()
        assertEquals(quarter, f.offset)
        assertEquals(setOf(ElementRef.DirectionRef(f.id)), added.selection)
        val piano = DirectionContent.Dynamic(DynamicMark.P)
        val replaced = done(MarkEdits.direction(piano, cursor(0, quarter)), added.score)
        assertEquals(listOf(piano), replaced.score.measure(0).directions.map { it.content })
        assertEquals("Replaced", replaced.done)
        // Text at the same moment is another kind of mark, so it goes beside it.
        val text = done(MarkEdits.direction(DirectionContent.Text("dolce"), cursor(0, quarter)), replaced.score)
        assertEquals(2, text.score.measure(0).directions.size)
    }

    @Test
    fun `in Edit mode a mark replaces the selected mark, and Delete removes it`() {
        val s = done(MarkEdits.direction(forte, cursor(0)), n.score("C5w")).score
        val f = ElementRef.DirectionRef(s.measure(0).directions.single().id)
        val tempo = DirectionContent.Tempo("Allegro")
        val replaced = done(MarkEdits.direction(tempo, null), s, setOf(f))
        assertEquals(listOf(tempo), replaced.score.measure(0).directions.map { it.content })
        val removed = done(LengthEdits.deletion(replaced.score, setOf(f)), replaced.score, setOf(f))
        assertEquals(emptyList(), removed.score.measure(0).directions)
        assertEquals("Removed tempo, Allegro", removed.done)
    }

    @Test
    fun `a mark can't go at the end of the staff, nor with nothing selected`() {
        val s = n.score("C5w")
        assertEquals(
            "The cursor is at the end of the staff. Move it back onto a note or rest to put a mark there.",
            refused(MarkEdits.direction(forte, cursor(0, NoteValue.WHOLE.ticks)), s),
        )
        assertEquals(MarkEdits.SELECT_A_PLACE, refused(MarkEdits.clef(Clef.BASS), s))
    }

    @Test
    fun `a key change rebarred into the first measure takes over its key`() {
        val s = n.score("C5w", "D5w").let { score ->
            val m = score.parts[0].measures
            score.copy(
                parts = listOf(
                    score.parts[0].copy(
                        measures = m.mapIndexed { i, x ->
                            if (i ==
                                1
                            ) {
                                x.copy(key = KeySignature(1))
                            } else {
                                x
                            }
                        },
                    ),
                ),
            )
        }
        val result = done(MarkEdits.time(TimeSignature(8, 4), cursor(0)), s).score
        assertEquals(listOf("C5w D5w"), result.staffText())
        assertEquals(KeySignature(1), result.measure(0).key)
    }
}
