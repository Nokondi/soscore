package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.layout.ElementRef

/**
 * Keyboard focus in the inspector, on a tablet-sized screen: a drop-down list opens on the value it has now, marked
 * as selected, and when the focused control goes with what it changed, focus goes back to the score, not to whatever
 * comes first on the screen.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class InspectorFocusTest {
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
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private val score get() = compose.onNodeWithContentDescription("Sheet music")

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        score.requestFocus()
        score.performKeyInput(block)
    }

    /** Moves the selection right until a note or rest is selected. */
    private fun selectFirstEvent() {
        repeat(MAX_STEPS) {
            val selected = viewModel.state.value.selection.firstOrNull()
            if (selected is ElementRef.NoteRef || selected is ElementRef.EventRef) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("No note or rest was reached")
    }

    /** Enters C in Add mode and selects it in Edit mode. */
    private fun selectANote() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        status("Entered. C 5")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstEvent()
    }

    @Test
    fun `a drop-down list opens with focus on its value, the one option selected`() {
        selectANote()
        compose.onNodeWithContentDescription("Octave, 5").performClick()
        val five = compose.onNodeWithContentDescription("5")
        five.assertIsSelected()
        compose.waitUntil(TIMEOUT) { five.fetchSemanticsNode().config.getOrNull(FOCUSED) == true }
        five.assertIsFocused()
        compose.onNodeWithContentDescription("4").assertIsNotSelected()
    }

    @Test
    fun `removing a grace note from the inspector gives the score focus`() {
        selectANote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
        compose.onNodeWithContentDescription("Acciaccatura").performClick()
        status("Added acciaccatura")
        val remove = compose.onNodeWithText("Remove grace note")
        remove.requestFocus()
        remove.performClick()
        status("Removed the acciaccatura")
        compose.waitForIdle()
        score.assertIsFocused()
    }

    @Test
    fun `turning a rest into a note from the inspector gives the score focus`() {
        selectFirstEvent()
        val turn = compose.onNodeWithText("Turn into a note")
        turn.requestFocus()
        turn.performClick()
        status("Turned into a note")
        compose.waitForIdle()
        score.assertIsFocused()
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val MAX_STEPS = 20
        val FOCUSED = SemanticsProperties.Focused
    }
}
