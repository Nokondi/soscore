package org.soscore.app.editor

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.app.sample.SampleScore
import org.soscore.editing.SelectionSummary
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Duration
import org.soscore.model.NoteValue

/** The palette shows what Add mode enters, and what's selected in Edit mode, greyed out when nothing is. */
class PaletteStateTest {
    private val score = SampleScore.create()
    private val state = EditorUiState(score, ScoreLayouter().layout(score))

    @Test
    fun `in Add mode it shows the length and kind entered, and the accidentals need the note just entered`() {
        val adding = state.copy(mode = EditMode.ADD, inputDuration = Duration(NoteValue.EIGHTH, 1), inputRest = true)
        val palette = PaletteState.of(adding, selected = null)
        assertEquals(NoteValue.EIGHTH, palette.value)
        assertTrue(palette.dotted)
        assertTrue(palette.rests)
        assertTrue(palette.enabled)
        assertFalse(palette.noteSelected)
    }

    @Test
    fun `in Edit mode it shows the selection, and is greyed out with nothing selected`() {
        val none = PaletteState.of(state, selected = null)
        assertFalse(none.enabled)
        assertEquals(null, none.value)

        val tiedHalf = PaletteState.of(state, SelectionSummary(Duration.HALF, rest = false, tied = true))
        assertTrue(tiedHalf.enabled)
        assertEquals(NoteValue.HALF, tiedHalf.value)
        assertTrue(tiedHalf.noteSelected)
        assertTrue(tiedHalf.tied)

        val rest = PaletteState.of(state, SelectionSummary(Duration.QUARTER, rest = true, tied = false))
        assertTrue(rest.rests)
        assertFalse(rest.noteSelected)
    }
}
