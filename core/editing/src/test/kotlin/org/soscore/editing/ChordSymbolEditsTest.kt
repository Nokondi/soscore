package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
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
}
