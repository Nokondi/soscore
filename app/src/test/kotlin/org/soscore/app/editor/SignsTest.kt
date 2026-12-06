package org.soscore.app.editor

import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import org.soscore.app.sample.SampleScore
import org.soscore.editing.EditResult
import org.soscore.editing.InputCursor
import org.soscore.layout.ScoreLayouter
import org.soscore.model.DirectionContent
import org.soscore.model.DynamicMark
import org.soscore.model.TimeSignature

/** The sign panels' items are named in words, and the dialogs say what's wrong with what's typed. */
class SignsTest {
    private val score = SampleScore.create()

    @Test
    fun `every item says in words what it is, with no symbols for screen readers`() {
        for (kind in SignKind.entries) {
            for (choice in Signs.choices(kind)) {
                assertTrue(choice.spoken.none { it in "/♩=#♯♭" }, "${kind.name}: ${choice.spoken}")
            }
        }
        val times = Signs.choices(SignKind.TIME).map { it.spoken }
        assertTrue("6 over 8" in times)
        assertTrue("common time" in times)
        val tempos = Signs.choices(SignKind.TEMPO).map { it.spoken }
        assertTrue("Allegro, quarter note equals 130" in tempos)
        assertEquals("pianississimo", Signs.choices(SignKind.DYNAMICS).first().spoken)
        assertEquals("Crescendo hairpin", Signs.choices(SignKind.DYNAMICS)[DynamicMark.entries.size].spoken)
    }

    @Test
    fun `the last item of the time, text and tempo panels asks for another in a dialog`() {
        for (kind in listOf(SignKind.TIME, SignKind.TEXT, SignKind.TEMPO)) {
            assertEquals(null, Signs.choices(kind).last().make)
        }
    }

    @Test
    fun `the time dialog makes a time signature, and says which field is wrong`() {
        val made = assertIs<Made.Sign>(made(SignKind.TIME, listOf("5", "8")))
        val result = assertIs<EditResult.Done>(made.make(InputCursor.START).apply(score, emptySet()))
        assertEquals(TimeSignature(5, 8), result.score.parts[0].measures[0].time)
        val wrong = assertIs<Made.Wrong>(made(SignKind.TIME, listOf("5", "3")))
        assertEquals(1, wrong.field)
        assertEquals("The beat must be 2, 4, 8 or 16.", wrong.reason)
        assertEquals(0, assertIs<Made.Wrong>(made(SignKind.TIME, listOf("", "4"))).field)
    }

    @Test
    fun `the tempo dialog takes text, a speed, or both`() {
        val made = assertIs<Made.Sign>(made(SignKind.TEMPO, listOf("", "96")))
        val result = assertIs<EditResult.Done>(made.make(InputCursor.START).apply(score, emptySet()))
        val directions = result.score.parts[0].measures[0].directions
        val tempo = directions.map { it.content }.filterIsInstance<DirectionContent.Tempo>()
        assertEquals(96, tempo.single().perMinute)
        val empty = assertIs<Made.Wrong>(made(SignKind.TEMPO, listOf("", "")))
        assertEquals("Type tempo text, a speed, or both.", empty.reason)
        assertEquals(1, assertIs<Made.Wrong>(made(SignKind.TEMPO, listOf("Lento", "fast"))).field)
    }

    @Test
    fun `sign buttons need somewhere to put the sign in Edit mode`() {
        val state = EditorUiState(score, ScoreLayouter().layout(score))
        assertEquals(false, SignPlacing.canPlace(state))
        assertEquals(true, SignPlacing.canPlace(state.copy(mode = EditMode.ADD)))
    }

    @Test
    fun `the palette's signs go where the mode puts them, the inspector's always to the selection, dialogs too`() {
        val state = MutableStateFlow(EditorUiState(score, ScoreLayouter().layout(score), mode = EditMode.ADD))
        val placed = mutableListOf<String>()
        val signs = SignPlacing(
            state,
            { change -> state.value = change(state.value) },
            { make -> placed += "by mode: ${make(null).name}" },
            { make -> placed += "selection: ${make(null).name}" },
        )
        val dynamic = Signs.choices(SignKind.DYNAMICS).first()
        signs.choose(SignKind.DYNAMICS, dynamic)
        signs.chooseForSelection(SignKind.DYNAMICS, dynamic)
        // "Other text…" from the inspector opens the dialog, whose text then changes the selection.
        signs.chooseForSelection(SignKind.TEXT, Signs.choices(SignKind.TEXT).last())
        assertEquals(SignKind.TEXT, state.value.signDialog)
        signs.placeFromDialog((made(SignKind.TEXT, listOf("dolce")) as Made.Sign).make)
        // And one from the palette goes by mode again.
        signs.choose(SignKind.TEXT, Signs.choices(SignKind.TEXT).last())
        signs.placeFromDialog((made(SignKind.TEXT, listOf("rit.")) as Made.Sign).make)
        assertEquals(
            listOf("by mode: Add dynamic", "selection: Add dynamic", "selection: Add text", "by mode: Add text"),
            placed,
        )
    }

    @Test
    fun `a tempo's speed counts the beat it's given, a quarter unless another is`() {
        val dottedQuarter = org.soscore.model.Duration(org.soscore.model.NoteValue.QUARTER, 1)
        val made = assertIs<Made.Sign>(made(SignKind.TEMPO, listOf("Allegro", "96"), dottedQuarter))
        val result = assertIs<EditResult.Done>(made.make(InputCursor.START).apply(score, emptySet()))
        val tempo = result.score.parts[0].measures[0].directions.map { it.content }
            .filterIsInstance<DirectionContent.Tempo>().single { it.text == "Allegro" && it.perMinute == 96 }
        assertEquals(dottedQuarter, tempo.beat)
    }
}
