package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.playback.Ending
import org.soscore.app.playback.MidiPlayer

/**
 * Playing the score: Play and Stop, and `Space`, saying where it starts and stops; stopping by itself, said why; and
 * an edit while it plays stopping it first. A stand-in plays, so nothing is heard.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class PlaybackFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()
    private val player = StandInPlayer()

    @Before
    fun start() {
        viewModel.playback.attach(player)
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.waitForIdle()
    }

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun play() {
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        shows("Playing from measure 1")
    }

    @Test
    fun `Play plays the score from its start, and Stop says where it got to`() {
        play()
        val midi = assertNotNull(player.playing)
        assertEquals("MThd", String(midi, 0, 4))
        assertEquals(0L, player.from)
        compose.onNode(hasText("Stop") and hasClickAction()).assertExists()
        // Two and a half seconds in: the second measure of 4/4 at a quarter = 120.
        player.position = 2_500
        compose.onNode(hasText("Stop") and hasClickAction()).performClick()
        shows("Stopped at measure 2")
        assertNull(player.playing)
        compose.onNode(hasText("Play") and hasClickAction()).assertExists()
        assertEquals(false, viewModel.state.value.playing)
    }

    @Test
    fun `Space on the score plays and stops`() {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { pressKey(Key.Spacebar) }
        shows("Playing from measure 1")
        player.position = 0
        score.performKeyInput { pressKey(Key.Spacebar) }
        shows("Stopped at measure 1")
    }

    @Test
    fun `playing that stops by itself says why`() {
        for ((why, said) in listOf(
            Ending.FINISHED to "Finished playing",
            Ending.INTERRUPTED to "another app is playing sound",
            Ending.UNPLUGGED to "headphones unplugged",
            Ending.FAILED to "Couldn't play the score",
        )) {
            play()
            compose.runOnIdle { player.end(why) }
            shows(said)
            compose.onNode(hasText("Play") and hasClickAction()).assertExists()
        }
    }

    @Test
    fun `an edit while it plays stops it first, and says so`() {
        play()
        compose.onNodeWithText("Add").performClick()
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { pressKey(Key.C) }
        shows("Stopped playing. Entered")
        assertNull(player.playing)
        assertTrue(player.stops > 0)
    }

    /** Plays nothing: keeps what it's asked to play, and ends when told to. */
    private class StandInPlayer : MidiPlayer {
        var playing: ByteArray? = null
        var from: Long? = null
        var stops = 0
        private var ended: ((Ending) -> Unit)? = null
        override var position: Long? = null

        override fun play(midi: ByteArray, fromMillis: Long, ended: (Ending) -> Unit) {
            playing = midi
            from = fromMillis
            this.ended = ended
        }

        override fun stop() {
            stops++
            playing = null
            ended = null
        }

        fun end(why: Ending) {
            val callback = ended
            stop()
            callback?.invoke(why)
        }
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
