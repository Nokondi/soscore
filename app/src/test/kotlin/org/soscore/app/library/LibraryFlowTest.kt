package org.soscore.app.library

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.SoscoreApp
import org.soscore.app.sample.SampleScore
import org.soscore.layout.ScoreLayouter

/**
 * The Library: it's where soscore starts; New score goes to the editor and Back comes back; a recent file opens in
 * the editor; one that's gone is offered for taking off the list; and Remove takes one off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class LibraryFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val recents get() = RecentFiles.of(compose.activity)

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun gone(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty()
    }

    /** Lists the file [file] as recent, as opening it would. */
    private fun listed(file: File, title: String) = runBlocking {
        val layout = ScoreLayouter().layout(SampleScore.create())
        recents.record(Uri.fromFile(file).toString(), file.name, title, layout)
    }

    private fun song(): File = File(compose.activity.cacheDir, "Song.musicxml").apply { writeText(SONG) }

    @Test
    fun `soscore starts in the Library, and New score goes to the editor and Back comes back`() {
        compose.setContent { SoscoreApp() }
        shows("No recent scores yet")
        // New score and Open are offered once: in the middle of the empty Library, not in the top bar as well.
        compose.onAllNodesWithText("New score").assertCountEquals(1)
        compose.onAllNodesWithText("Open…").assertCountEquals(1)
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        shows("New piano score")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        shows("No recent scores yet")
    }

    @Test
    fun `a recent file opens in the editor`() {
        listed(song(), "A song")
        compose.setContent { SoscoreApp() }
        shows("A song")
        compose.onNodeWithText("Song.musicxml").performClick()
        // A file:// address on the test's machine is named by its whole path; on a device, by the file's name.
        shows("Song.musicxml: 1 part")
    }

    @Test
    fun `a recent file that's gone is offered for taking off the list`() {
        val missing = File(compose.activity.cacheDir, "Gone.musicxml")
        listed(missing, "")
        compose.setContent { SoscoreApp() }
        shows("Gone.musicxml")
        compose.onNodeWithText("Gone.musicxml").performClick()
        shows("Couldn't open Gone.musicxml")
        // The dialog's button, not the card's.
        compose.onNode(hasText("Remove from list") and hasAnyAncestor(isDialog())).performClick()
        shows("No recent scores yet")
    }

    @Test
    fun `Remove takes a file off the list`() {
        listed(song(), "A song")
        compose.setContent { SoscoreApp() }
        shows("A song")
        compose.onNodeWithContentDescription("Remove A song from the list").performClick()
        gone("A song")
        shows("No recent scores yet")
        compose.onAllNodesWithText("New score").assertCountEquals(1)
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
