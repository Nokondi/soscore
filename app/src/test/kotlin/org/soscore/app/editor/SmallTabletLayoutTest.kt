package org.soscore.app.editor

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The editor on a 7-inch tablet held sideways: too narrow for all of the top bar's buttons beside the title, so the
 * title stays, with undo, redo and Add and Edit mode, and the rest go in a "More options" menu. The palette is beside
 * the score, so the mode switch is in the top bar, not in the palette.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w960dp-h600dp-land")
class SmallTabletLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("More options")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `the title, undo, redo and the mode switch stay in the top bar, the rest in a menu`() {
        compose.onNodeWithText(viewModel.state.value.title, substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Undo").assertIsDisplayed()
        compose.onNodeWithText("Add").assertIsDisplayed()
        compose.onNodeWithText("Edit").assertIsDisplayed()
        compose.onNodeWithContentDescription("More options").performClick()
        for (item in listOf("Save", "Open…", "Zoom in", "Keyboard shortcuts")) {
            compose.onNode(hasText(item)).assertIsDisplayed()
        }
    }

    /** Add and Edit mode are offered once, by the top bar or the palette, whichever has them at this width. */
    private fun modeSwitchOffered() {
        compose.onAllNodes(hasText("Add") and hasClickAction()).assertCountEquals(1)
        compose.onAllNodes(hasText("Edit") and hasClickAction()).assertCountEquals(1)
        compose.onNodeWithText("Add").performClick()
        compose.waitUntil(TIMEOUT) { viewModel.state.value.mode == EditMode.ADD }
    }

    @Test
    fun `the mode switch is offered on a smaller tablet held sideways`() = modeSwitchOffered()

    @Test
    @Config(qualifiers = "w700dp-h1000dp-port")
    fun `the mode switch is offered at medium widths, between a phone's and the top bar's full width`() =
        modeSwitchOffered()

    @Test
    @Config(qualifiers = "w700dp-h1000dp-port", fontScale = 2f)
    fun `the mode switch is offered at medium widths with the largest text`() = modeSwitchOffered()

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
