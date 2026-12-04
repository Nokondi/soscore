package org.soscore.app.editor

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.soscore.app.sample.SampleScore
import org.soscore.editing.InputCursor
import org.soscore.editing.Ranges
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreLayouter
import org.soscore.layout.TextKind
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Measure
import org.soscore.model.Part
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata

/** Where playing starts: a range alone, a symbol, the input cursor, or the start. */
class PlayStartTest {
    private val mark = Direction(ElementId("mark"), offset = 960, content = DirectionContent.Dynamic(DynamicMark.F))
    private val measures = listOf(
        Measure.singleStaff(ElementId("m0"), SampleScore.parseEvents("C4q D4q E4q F4q")),
        Measure.singleStaff(ElementId("m1"), SampleScore.parseEvents("G4h A4h")).copy(directions = listOf(mark)),
        Measure.singleStaff(ElementId("m2"), SampleScore.parseEvents("B4w")),
    )
    private val score = Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Piano", measures)))
    private val state = EditorUiState(score, ScoreLayouter().layout(score))

    private fun event(measure: Int, index: Int) = ElementRef.EventRef(measures[measure].staves[0].events[index].id)

    @Test
    fun `a note or rest plays from itself, a mark from where it is`() {
        assertEquals(PlayStart(1, 960 * 2), PlayStart.at(score, event(1, 1)))
        assertEquals(PlayStart(0, 960 * 3), PlayStart.at(score, ElementRef.NoteRef(event(0, 3).eventId, 0)))
        assertEquals(PlayStart(1, 960), PlayStart.at(score, ElementRef.DirectionRef(mark.id)))
    }

    @Test
    fun `a sign plays from its measure, an end barline from the next, and the title from nowhere in particular`() {
        assertEquals(PlayStart(2), PlayStart.at(score, ElementRef.AttributeRef(ElementId("m2"), AttributeKind.CLEF)))
        assertEquals(PlayStart(1), PlayStart.at(score, ElementRef.BarlineRef(ElementId("m1"), start = true)))
        assertEquals(PlayStart(2), PlayStart.at(score, ElementRef.BarlineRef(ElementId("m1"), start = false)))
        assertEquals(PlayStart(2), PlayStart.at(score, ElementRef.BarlineRef(ElementId("m2"), start = false)))
        assertNull(PlayStart.at(score, ElementRef.TextRef(TextKind.TITLE)))
    }

    @Test
    fun `a range plays alone, from its first measure to its last, whichever way it was selected`() {
        assertEquals(PlayStart(1, until = 2), PlayStart.at(score, Ranges.range(score, 2, 1, 0, 0)))
        assertEquals(PlayStart(1, until = 1), PlayStart.at(score, Ranges.range(score, 1, 1, 0, 0)))
    }

    @Test
    fun `Play starts at the cursor in Add mode, the selection in Edit mode, or else the start`() {
        assertEquals(PlayStart.START, PlayStart.of(state))
        assertEquals(PlayStart(1, 960 * 2), PlayStart.of(state.copy(selection = setOf(event(1, 1)))))
        assertEquals(PlayStart.START, PlayStart.of(state.copy(selection = setOf(ElementRef.TextRef(TextKind.TITLE)))))
        val range = Ranges.range(score, 0, 1, 0, 0)
        assertEquals(PlayStart(0, until = 1), PlayStart.of(state.copy(selection = Ranges.selection(score, range))))
        val adding = state.copy(
            mode = EditMode.ADD,
            cursor = InputCursor(0, 0, 2, 0, 4),
            selection = setOf(event(0, 0)),
        )
        assertEquals(PlayStart(2, 0), PlayStart.of(adding))
    }
}
