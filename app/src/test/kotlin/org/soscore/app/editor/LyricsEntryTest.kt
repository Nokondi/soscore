package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.layout.ElementRef
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Syllabic

/**
 * Entering a verse in the lyrics field, as a person would: `Ctrl+L` on a note, then typing, with space, hyphen and
 * underscore moving on, or the field's buttons; `Enter` finishing, back on the score.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class LyricsEntryTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        status("New piano score")
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        for (key in listOf(Key.C, Key.D, Key.E, Key.F)) keys { pressKey(key) }
        status("Entered. F 5, quarter note")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() is ElementRef.NoteRef) return@repeat
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits for [condition], asking for the screen's nodes each time, which lets the edits' results come in. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText("")).fetchSemanticsNodes()
        condition()
    }

    private val score get() = compose.onNodeWithContentDescription("Sheet music")

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        score.requestFocus()
        score.performKeyInput(block)
    }

    private val field get() = compose.onNode(hasSetTextAction())

    private fun type(text: String) {
        field.performTextInput(text)
        compose.waitForIdle()
    }

    private fun lyrics(): List<List<Lyric>> = viewModel.state.value.score.parts[0].measures[0].staves[0].events
        .map { (it as NoteEvent).lyrics }

    @Test
    fun `Control L opens the field, and typing with hyphens and spaces enters a word a syllable at a time`() {
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1, under C 5")
        field.assertIsFocused()
        type("Glo")
        type("-")
        // What was entered, and where the field is now.
        status("Entered Glo. D 5, quarter note, beat 2")
        type("ri")
        type("-")
        type("a")
        type(" ")
        type("in")
        field.performKeyInput { pressKey(Key.Enter) }
        waitFor { viewModel.state.value.lyricEntry == null }
        waitFor { lyrics()[3].isNotEmpty() }
        assertEquals(
            listOf(
                listOf(Lyric(1, "Glo", Syllabic.FIRST)),
                listOf(Lyric(1, "ri", Syllabic.MIDDLE)),
                listOf(Lyric(1, "a", Syllabic.LAST)),
                listOf(Lyric(1, "in")),
            ),
            lyrics(),
        )
        // Back on the score, on the last syllable entered.
        score.assertIsFocused()
        val last = viewModel.state.value.score.parts[0].measures[0].staves[0].events[3].id
        assertEquals(setOf<ElementRef>(ElementRef.LyricRef(last, 1)), viewModel.state.value.selection)
    }

    @Test
    fun `the field's buttons do what its keys do, and Shift Tab goes back`() {
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1")
        type("Ah")
        compose.onNodeWithText("Hold over next note").performClick()
        status("Entered Ah. D 5")
        // Nothing typed, nothing entered: it just moves on.
        compose.onNodeWithText("Next word").performClick()
        status("Verse 1, E 5")
        type("oh")
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        status("Entered oh. D 5")
        compose.onNodeWithText("Verse below").performClick()
        status("Verse 2, D 5")
        type("two")
        compose.onNodeWithText("Done").performClick()
        waitFor { viewModel.state.value.lyricEntry == null }
        waitFor { lyrics()[1].isNotEmpty() }
        assertEquals(listOf(Lyric(1, "Ah", held = true)), lyrics()[0])
        assertEquals(listOf(Lyric(2, "two")), lyrics()[1])
        assertEquals(listOf(Lyric(1, "oh")), lyrics()[2])
    }

    @Test
    fun `a space typed with Shift, or a hyphen with Control, is part of the syllable`() {
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1")
        type("ma")
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Spacebar) } }
        type("a")
        field.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Minus) } }
        type("b")
        field.performKeyInput { pressKey(Key.Enter) }
        waitFor { lyrics()[0].isNotEmpty() }
        assertEquals(listOf(Lyric(1, "ma a-b")), lyrics()[0])
    }

    @Test
    fun `a button that moves the field gives the keys back to it, so the next syllable goes in`() {
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1")
        type("Glo")
        // Tabbed to, as a keyboard user reaches it, then pressed.
        val next = compose.onNodeWithText("Next syllable")
        next.requestFocus()
        next.assertIsFocused()
        next.performKeyInput { pressKey(Key.Enter) }
        status("Entered Glo. D 5")
        waitFor { viewModel.state.value.lyricEntry?.eventId != firstNote }
        field.assertIsFocused()
        compose.onNodeWithText("Verse below").apply {
            requestFocus()
            performKeyInput { pressKey(Key.Enter) }
        }
        status("Verse 2, D 5")
        field.assertIsFocused()
    }

    private val firstNote get() = viewModel.state.value.score.parts[0].measures[0].staves[0].events[0].id

    @Test
    fun `opening another score closes the lyrics field, which was under a note of the score before`() {
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1")
        type("Ah")
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        status("Create score")
        compose.onNodeWithText("Create score").performClick()
        // The notes entered are unsaved: they're let go, as "Don't save" does.
        waitFor { viewModel.state.value.askSave != null }
        compose.runOnUiThread { viewModel.documents.leaveWithoutSaving() }
        status("New piano score")
        // Closed with the old score, not left under a note that's gone.
        assertEquals(null, viewModel.state.value.lyricEntry)
        assertEquals(0, compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size, "no field is left")
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEPS = 10
    }
}
