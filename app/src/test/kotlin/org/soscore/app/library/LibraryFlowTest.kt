package org.soscore.app.library

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.SoscoreApp
import org.soscore.app.editor.EditorViewModel
import org.soscore.app.sample.SampleScore
import org.soscore.layout.ScoreLayouter

/**
 * The Library: it's where soscore starts; New score goes to the editor and Back comes back; a recent file opens in
 * the editor; one that's gone is offered for taking off the list; and Remove takes one off.
 */
@OptIn(ExperimentalTestApi::class)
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

    @Test
    fun `the editor edits the score of the view model the app was given`() {
        val given = EditorViewModel()
        compose.setContent { SoscoreApp(viewModel = given) }
        shows("No recent scores yet")
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        shows("New piano score")
        compose.onNodeWithText("Add").performClick()
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { pressKey(Key.C) }
        shows("Entered. C 5")
        // The note went into the given view model's score, the one the Library created.
        compose.waitUntil(TIMEOUT) { given.state.value.unsaved }
    }

    @Test
    fun `About shows the licences and privacy policy, each a heading, and Close closes it`() {
        compose.setContent { SoscoreApp() }
        // The Library shows once the app has looked for a draft, off the main thread.
        shows("No recent scores yet")
        compose.onNodeWithText("About").performClick()
        shows("About SOScore")
        for (section in listOf("Licence", "Privacy", "Built with", "Music font: Bravura")) {
            compose.onNode(hasText(section) and isHeading()).assertExists()
        }
        // The font's licence is shown in full, as it asks.
        shows("SIL OPEN FONT LICENSE Version 1.1")
        compose.onNodeWithText("Privacy policy").assertHasClickAction()
        compose.onNodeWithText("Close").performClick()
        gone("About SOScore")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port")
    fun `on a phone, the top bar's buttons are in its More options menu, beside the title`() {
        listed(song(), "A song")
        compose.setContent { SoscoreApp() }
        shows("A song")
        compose.onNode(hasText("SOScore") and isHeading()).assertExists()
        compose.onAllNodesWithText("About").assertCountEquals(0)
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("New score").assertExists()
        compose.onNodeWithText("Open…").assertExists()
        compose.onNodeWithText("About").performClick()
        shows("About SOScore")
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
