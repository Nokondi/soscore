package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The editor on a phone held upright: the continuous view by default, the top bar's view buttons in a "More options"
 * menu, the palette across the bottom, expanding to show every button, and the inspector below the score.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-port")
class PhoneLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.waitUntil(TIMEOUT) { viewModel.state.value.continuous }
    }

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun more(item: String) {
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test
    fun `a phone shows the continuous view, the score on one line`() {
        compose.waitForIdle()
        val page = viewModel.state.value.layout.pages.single()
        assertEquals(1, page.systems.size)
        assertTrue(page.width > page.height)
    }

    @Test
    fun `the view's buttons are in a menu, and switching to pages is said and stays chosen`() {
        compose.onNodeWithContentDescription("More options").performClick()
        for (item in listOf("Zoom in", "Zoom out", "Fit height", "Page view", "Show inspector", "Keyboard shortcuts")) {
            compose.onNodeWithText(item).assertIsDisplayed()
        }
        compose.onNodeWithText("Page view").performClick()
        shows(EditorViewModel.PAGE_VIEW)
        compose.waitUntil(TIMEOUT) { !viewModel.state.value.continuous }
        // Chosen, so the window's width no longer decides.
        compose.runOnIdle { viewModel.views.follow(compact = true) }
        compose.waitForIdle()
        assertEquals(false, viewModel.state.value.continuous)
    }

    @Test
    fun `Play is beside Add and Edit at the bottom, once, never in a menu`() {
        compose.onAllNodes(hasText("Play") and hasClickAction()).assertCountEquals(1)
        compose.onNode(hasText("Play") and hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun `Control Shift V switches the view`() {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.V) } } }
        shows(EditorViewModel.PAGE_VIEW)
        score.performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.V) } } }
        shows(EditorViewModel.CONTINUOUS_VIEW)
    }

    @Test
    fun `the palette expands to show every button, and says whether it is`() {
        val state = { s: String -> SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s) }
        compose.onNode(hasContentDescription("Palette") and state("collapsed")).performClick()
        compose.onNode(hasContentDescription("Palette") and state("expanded")).assertIsDisplayed()
        // Every button shows at once, the sign buttons too, without scrolling.
        compose.onNodeWithContentDescription("Tempo…").assertIsDisplayed()
    }

    @Test
    fun `the inspector shows below the score`() {
        more("Show inspector")
        shows("Nothing selected")
        val inspector = compose.onNodeWithText("Inspector").fetchSemanticsNode().boundsInRoot
        val score = compose.onNodeWithContentDescription("Sheet music").fetchSemanticsNode().boundsInRoot
        assertTrue(inspector.top >= score.bottom - 1f, "the inspector is below the score")
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
