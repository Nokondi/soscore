package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.sample.SampleScore
import org.soscore.layout.ScoreLayouter

/**
 * The inspector beside the score is one panel for as long as the editor is open: the editor gives the palette a new
 * inspector each time it's redrawn, and the panel shows the latest without being made again, so it keeps its
 * keyboard focus, scroll position and text not yet entered.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class PaletteLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val score = SampleScore.create()
    private val state = EditorUiState(score, ScoreLayouter().layout(score))
    private val actions = PaletteActions(length = {}, dot = {}, rests = {}, accidental = {}, tie = {})

    @Test
    fun `the inspector is kept as the editor is redrawn, showing the latest`() {
        var made = 0
        var redraws by mutableIntStateOf(0)
        compose.setContent {
            // Read here, so each redraw makes a new inspector, as the editor does (`inspectorSlot`).
            val drawn = redraws
            WithPalette(state, actions, inspector = slot(drawn) { made++ }) { Box {} }
        }
        repeat(REDRAWS) {
            compose.runOnIdle { redraws++ }
            compose.waitForIdle()
        }
        compose.onNodeWithText("Inspector, drawn $REDRAWS times").assertExists()
        assertEquals(1, made)
    }

    private companion object {
        const val REDRAWS = 3
    }
}

/**
 * An inspector, made outside composition as the editor's is, so it's a new one each time: calls [onMade] when it's
 * put on screen.
 */
private fun slot(drawn: Int, onMade: () -> Unit): @Composable (Boolean) -> Unit = {
    DisposableEffect(Unit) {
        onMade()
        onDispose {}
    }
    Text("Inspector, drawn $drawn times")
}
