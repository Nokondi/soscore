package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.soscore.layout.ElementRef

/**
 * The lyrics panel on a short phone screen at twice the usual font size: kept within the screen, with its last
 * button, Done, scrolled to and pressed.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h480dp-port")
class LyricPanelSmallScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.waitUntil(TIMEOUT) { viewModel.state.value.continuous }
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    @Test
    fun `the panel stays on the screen, and Done can be scrolled to and pressed`() {
        // The sample score, in the continuous view, with a note selected.
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() is ElementRef.NoteRef) return@repeat
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.L) } }
        status("Lyric, verse 1")
        val screen = compose.onRoot().getBoundsInRoot()
        val done = compose.onNodeWithText("Done")
        done.performScrollTo()
        val bounds = done.getBoundsInRoot()
        assertTrue(bounds.top >= screen.top && bounds.bottom <= screen.bottom + 0.5.dp, "$bounds within $screen")
        done.performClick()
        status("Lyrics done")
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEPS = 10
    }
}
