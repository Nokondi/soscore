package org.soscore.app

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.library.RecentFiles

/**
 * Files other apps ask soscore to open: which intents carry one; a file opens in the editor, and one that can't be
 * found again later isn't listed as recent; and one that comes while the score has unsaved changes asks first.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class ReceivedFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun song(): Uri = Uri.fromFile(File(compose.activity.cacheDir, "Song.musicxml").apply { writeText(SONG) })

    @Test
    fun `a file comes with a view or a send, and not with the launcher`() {
        val uri = Uri.parse("content://files/Song.musicxml")
        assertEquals(uri, Received.uriOf(Intent(Intent.ACTION_VIEW, uri)))
        val send = Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uri)
        assertEquals(uri, Received.uriOf(send))
        assertNull(Received.uriOf(Intent(Intent.ACTION_MAIN)))
        assertNull(Received.uriOf(Intent(Intent.ACTION_SEND)))
        assertNull(Received.uriOf(null))
    }

    @Test
    fun `a file opens in the editor, and one that can't be found again isn't listed as recent`() {
        var received by mutableStateOf<Received?>(Received(song(), canSave = false, lasting = false))
        compose.setContent { SoscoreApp(received = received, onReceive = { received = null }) }
        // A file:// address on the test's machine is named by its whole path; on a device, by the file's name.
        shows("Song.musicxml: 1 part")
        assertNull(received)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        shows("No recent scores yet")
    }

    @Test
    fun `a file that can be found again but not saved back to is still listed as recent`() {
        var received by mutableStateOf<Received?>(Received(song(), canSave = false, lasting = true))
        compose.setContent { SoscoreApp(received = received, onReceive = { received = null }) }
        shows("Song.musicxml: 1 part")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        shows("Recent scores")
        compose.waitUntil(TIMEOUT) {
            runBlocking { RecentFiles.of(compose.activity).all.first().any { it.name.endsWith("Song.musicxml") } }
        }
    }

    @Test
    fun `a file that comes while the score has unsaved changes asks first`() {
        var received by mutableStateOf<Received?>(null)
        compose.setContent { SoscoreApp(received = received, onReceive = { received = null }) }
        shows("No recent scores yet")
        compose.onAllNodesWithText("New score").onFirst().performClick()
        compose.onNodeWithText("Create score").performClick()
        shows("New piano score")
        compose.onNodeWithText("Add").performClick()
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { pressKey(Key.C) }
        shows("Entered. C 5")

        received = Received(song(), canSave = false, lasting = false)
        shows("Save changes to Untitled score?")
        compose.onNodeWithText("Don't save").performClick()
        shows("Song.musicxml: 1 part")
    }

    private companion object {
        const val TIMEOUT = 10_000L

        val SONG = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Voice</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef></attributes>
                  <note><pitch><step>C</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
    }
}
