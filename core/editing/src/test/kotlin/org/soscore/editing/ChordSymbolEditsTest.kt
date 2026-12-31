package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.soscore.layout.ElementRef
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/** A chord symbol, selected: removed, copied with its measures, and moved with the music when it's rebarred. */
class ChordSymbolEditsTest {
    private val n = Notation()
    private val quarter = NoteValue.QUARTER.ticks
    private val g7 = DirectionContent.ChordSymbol(ChordNote(Step.G), ChordKind.DOMINANT)
    private val c = DirectionContent.ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR)

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef> = emptySet()): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    private fun Score.measure(m: Int) = parts[0].measures[m]

    /** C at beat 1 and G7 at beat 3 of the first measure of "C5w", "D5w". */
    private fun leadSheet(): Score {
        val s = n.score("C5w", "D5w")
        val chords = listOf(Direction(ElementId("c"), 0, c), Direction(ElementId("g7"), 2 * quarter, g7))
        val measures = s.parts[0].measures
        val first = measures[0].copy(directions = chords)
        return s.copy(parts = listOf(s.parts[0].copy(measures = listOf(first) + measures.drop(1))))
    }

    @Test
    fun `Delete removes the selected chord symbol, saying which in words`() {
        val s = leadSheet()
        val selected = setOf(ElementRef.DirectionRef(ElementId("g7")))
        assertEquals(listOf("Remove"), MarkEdits.available(s, selected).map { it.name })
        val removed = done(LengthEdits.deletion(s, selected), s, selected)
        assertEquals(listOf(c), removed.score.measure(0).directions.map { it.content })
        assertEquals("Removed chord symbol, G seven", removed.done)
    }

    @Test
    fun `copied measures paste with their chord symbols, at their beats, as new marks`() {
        val s = leadSheet()
        val clip = assertNotNull(Clipboard.copy(s, Ranges.selection(s, Ranges.range(s, 0, 0, 0, 0))))
        val pasted = done(Clipboard.paste(clip), s, setOf(ElementRef.NoteRef(s.find("D5w").id, 0))).score
        val copies = pasted.measure(1).directions
        assertEquals(listOf(0 to c, 2 * quarter to g7), copies.map { it.offset to it.content })
        assertNotEquals(s.measure(0).directions.map { it.id }, copies.map { it.id })
        assertEquals(2, pasted.measure(0).directions.size)
    }

    @Test
    fun `a chord symbol moves with the music when it's rebarred`() {
        val at = InputCursor(0, 0, 0, 0, MIDDLE_LINE)
        val result = done(MarkEdits.time(TimeSignature(2, 4), at), leadSheet()).score
        // Beat 3 of the 4/4 measure is beat 1 of the second 2/4 one.
        assertEquals(listOf(c), result.measure(0).directions.map { it.content })
        assertEquals(listOf(0 to g7), result.measure(1).directions.map { it.offset to it.content })
    }

    @Test
    fun `the field's place moves a beat at a time, across the barline, and stops at the ends of the staff`() {
        val s = n.score("C5h D5h", "E5w")
        val start = ChordEdits.place(s, ElementRef.NoteRef(s.find("C5h").id, 0))
        assertEquals(ChordPlace(0, 0, 0, 0), start)
        val beats = generateSequence(start) { ChordEdits.next(s, it) }.toList()
        assertEquals(8, beats.size)
        assertEquals(ChordPlace(0, 0, 1, 3 * quarter), beats.last())
        assertEquals("beat 2, measure 1", ChordEdits.where(s, beats[1]))
        // Beat 2 falls in the half note: the field shows by it.
        assertEquals(ElementRef.NoteRef(s.find("C5h").id, 0), ChordEdits.anchor(s, beats[1]))
        assertEquals(ChordPlace(0, 0, 0, 3 * quarter), ChordEdits.previous(s, ChordPlace(0, 0, 1, 0)))
        assertEquals(ChordPlace(0, 0, 0, quarter), ChordEdits.previous(s, ChordPlace(0, 0, 0, quarter + 1)))
        assertNull(ChordEdits.previous(s, ChordPlace(0, 0, 0, 0)))
    }

    @Test
    fun `a chord symbol is put at a moment, changed there, and taken away by nothing`() {
        val s = n.score("C5w")
        val place = ChordPlace(0, 0, 0, 2 * quarter)
        val next = ChordPlace(0, 0, 0, 3 * quarter)
        val added = done(ChordEdits.set(place, g7, next, "beat 4, measure 1"), s)
        assertEquals(listOf(2 * quarter to g7), added.score.measure(0).directions.map { it.offset to it.content })
        assertEquals("Added chord symbol, G seven", added.done)
        assertEquals("beat 4, measure 1", added.where)
        val changed = done(ChordEdits.set(place, c), added.score)
        assertEquals("Changed to chord symbol, C major", changed.done)
        val id = added.score.measure(0).directions.single().id
        assertEquals(setOf(ElementRef.DirectionRef(id)), changed.selection, "the same mark, still selected")
        val removed = done(ChordEdits.set(place, null), changed.score)
        assertEquals(emptyList(), removed.score.measure(0).directions)
        assertEquals("Removed chord symbol, C major", removed.done)
        assertEquals(false, ChordEdits.changes(removed.score, place, null))
    }

    @Test
    fun `a selected chord symbol is changed by its name typed, or refused saying what was read`() {
        val s = leadSheet()
        val selected = setOf(ElementRef.DirectionRef(ElementId("g7")))
        val changed = done(ChordEdits.typed("Bbm7b5/F"), s, selected)
        assertEquals("Changed to chord symbol, B flat half-diminished, over F", changed.done)
        val refusal = assertIs<EditResult.Refused>(ChordEdits.typed("G7x").apply(s, selected, IdSource.counting()))
        assertEquals("I can read G seven, but not \"x\". Try G7.", refusal.reason)
        val removed = done(ChordEdits.typed(""), s, selected)
        assertEquals(listOf(c), removed.score.measure(0).directions.map { it.content })
    }
}
