package org.soscore.app.editor

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.soscore.app.playback.Ending
import org.soscore.app.playback.MidiPlayer
import org.soscore.editing.Edit
import org.soscore.editing.EditResult
import org.soscore.editing.Ranges
import org.soscore.layout.ElementRef
import org.soscore.model.IdSource
import org.soscore.model.Score
import org.soscore.playback.Timelines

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

    /** Waits for the measure playing to be [index], moving Robolectric's clock on, as the player is looked at. */
    private fun following(index: Int) = compose.waitUntil(TIMEOUT) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS))
        viewModel.state.value.playingMeasure == index
    }

    private fun play() {
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        shows("Playing from measure 1")
    }

    @Test
    fun `Play plays the score from its start, and Stop says where it got to`() {
        compose.onNode(hasText("Play") and hasClickAction() and BUTTON).assertExists()
        play()
        compose.onNode(hasText("Stop") and hasClickAction() and BUTTON).assertExists()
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
    fun `the measure playing follows the player, and is let go when it stops`() {
        play()
        assertNull(viewModel.state.value.playingMeasure, "nothing heard yet")
        player.position = 0
        following(0)
        // Two and a half seconds in: the second measure of 4/4 at a quarter = 120.
        player.position = 2_500
        following(1)
        compose.onNode(hasText("Stop") and hasClickAction()).performClick()
        shows("Stopped at measure 2")
        assertNull(viewModel.state.value.playingMeasure)
    }

    /** When measure [index] is first played, in milliseconds from the start of the score. */
    private fun millisOf(index: Int): Long {
        val timeline = Timelines.of(viewModel.state.value.score)
        return timeline.millisAt(assertNotNull(timeline.firstPlayed(index)).start)
    }

    @Test
    fun `a selected range plays alone, and Shift+Space plays from the start`() {
        val score = viewModel.state.value.score
        compose.runOnIdle { viewModel.ranges.selected(Ranges.selection(score, Ranges.range(score, 2, 3, 0, 0))) }
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        shows("Playing measures")
        assertEquals(millisOf(2), player.from)
        val score2 = compose.onNodeWithContentDescription("Sheet music")
        score2.requestFocus()
        score2.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Spacebar) } }
        shows("Playing from measure 1")
        assertEquals(0L, player.from)
    }

    @Test
    fun `a symbol's menu, and its actions, play from it`() {
        val score = viewModel.state.value.score
        val event = score.parts.first().measures[3].staves[0].events.first()
        val ref = ElementRef.EventRef(event.id)
        compose.runOnIdle { viewModel.menus.items(ref).first { it.label == "Play from here" }.run() }
        shows("Playing from measure")
        assertEquals(millisOf(3), player.from)
        compose.runOnIdle { viewModel.editing.actionsFor(ref).first { it.label == "Play from here" } }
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
    fun `playing that can't start says why, not that it's playing, and leaves Play to try again`() {
        // The synthesizer failing, or another app keeping the sound (audio focus refused): ended before play returns.
        for ((why, said) in listOf(
            Ending.FAILED to "Couldn't play the score",
            Ending.INTERRUPTED to "Stopped playing: another app is playing sound",
        )) {
            player.failing = why
            compose.onNode(hasText("Play") and hasClickAction()).performClick()
            shows(said)
            // Long enough for following to have moved the measure on, had it started.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS * 4))
            compose.waitForIdle()
            compose.onNode(hasText(said)).assertExists()
            compose.onNode(hasText("Play") and hasClickAction() and BUTTON).assertExists()
            assertEquals(false, viewModel.state.value.playing)
            assertNull(viewModel.state.value.playingMeasure)
        }
        player.failing = null
        play()
    }

    @Test
    fun `playing started while an edit is being made stops when the edit is shown, and says so`() {
        val release = CountDownLatch(1)
        // An edit that waits on the editing thread until it's let go, as a long score's layout can take a while.
        val slow = object : Edit {
            override val name = "Slow edit"

            override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
                release.await(TIMEOUT, TimeUnit.MILLISECONDS)
                return EditResult.Done(score, selection, "Slow edit made")
            }
        }
        compose.runOnIdle { viewModel.editing.edit(slow) }
        // Play, meanwhile, takes the score as it was before the edit.
        play()
        assertNotNull(player.playing)
        release.countDown()
        shows("Stopped playing. Slow edit made")
        assertNull(player.playing)
        assertEquals(false, viewModel.state.value.playing)
        compose.onNode(hasText("Play") and hasClickAction()).assertExists()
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

    /** Plays nothing: keeps what it's asked to play, and ends when told to, or at once, as [failing] says, if set. */
    private class StandInPlayer : MidiPlayer {
        var playing: ByteArray? = null
        var from: Long? = null
        var stops = 0
        var failing: Ending? = null
        private var ended: ((Ending) -> Unit)? = null
        override var position: Long? = null

        override fun play(midi: ByteArray, fromMillis: Long, ended: (Ending) -> Unit) {
            failing?.let { return ended(it) }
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
        const val STEP_MS = 50L

        /** A node screen readers call a button. */
        val BUTTON = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
    }
}
