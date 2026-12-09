package org.soscore.app.editor

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.files.DocumentStore
import org.soscore.app.files.PickedFile
import org.soscore.app.files.ScoreFile

/**
 * The score's file over the app's life: asking whether to save before New or Back loses changes, then carrying on;
 * a draft kept when the app goes into the background, recovered when it starts again; and the last file reopened.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class DocumentFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val viewModel = EditorViewModel()

    /** Shows the editor, keeping drafts in the app's storage, as the app does. */
    private fun start(vm: EditorViewModel = viewModel) {
        compose.setContent { EditorScreen(viewModel = vm) }
        compose.runOnUiThread { vm.drafts.attach(store, reopen = { Picked(it) }, reopenLast = false) }
        compose.waitForIdle()
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits for [done], letting the main thread run meanwhile, as coroutines on it need. */
    private fun waitFor(done: () -> Boolean) {
        repeat((TIMEOUT / STEP_MS).toInt()) {
            compose.waitForIdle()
            if (done()) return
            Thread.sleep(STEP_MS)
        }
        error("Never happened")
    }

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    private fun newScoreWithANote() {
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        status("New piano score")
        compose.onNodeWithText("Add").performClick()
        keys { pressKey(Key.C) }
        status("Entered. C 5")
    }

    private val store get() = DocumentStore(File(compose.activity.filesDir, "documents"))

    @Test
    fun `New with unsaved changes asks first, and Don't save starts the new score`() {
        start()
        newScoreWithANote()
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        compose.onNodeWithText("Save changes to Untitled score?").assertExists()
        // The buttons are read, and reached with Tab, in the order they're shown, left to right.
        val buttons = compose.onAllNodes(hasClickAction() and hasAnyAncestor(isDialog())).fetchSemanticsNodes()
        val names = buttons.map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString().orEmpty() }
        assertEquals(listOf("Cancel", "Don't save", "Save"), names)
        assertEquals(buttons.sortedBy { it.boundsInRoot.left }, buttons)
        compose.onNodeWithText("Don't save").performClick()
        status("New piano score")
        assertEquals(false, viewModel.state.value.unsaved)
    }

    @Test
    fun `a new score forgets a slur and hairpin being entered on the score before`() {
        start()
        newScoreWithANote()
        keys { pressKey(Key.S) }
        status("Slur started")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Crescendo hairpin started")
        assertNotNull(viewModel.state.value.slurFrom)
        assertNotNull(viewModel.state.value.hairpinFrom)
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        compose.onNodeWithText("Don't save").performClick()
        status("New piano score")
        assertEquals(null, viewModel.state.value.slurFrom)
        assertEquals(null, viewModel.state.value.hairpinFrom)
    }

    @Test
    fun `Save carries on once the score is saved, after asking where`() {
        start()
        newScoreWithANote()
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        compose.onNodeWithText("Save").performClick()
        waitFor { viewModel.state.value.saveAs != null }
        val file = Kept("Piece.musicxml")
        compose.runOnUiThread { viewModel.saving.saveTo(file) }
        // Saved, then the new score it was asked for.
        status("New piano score")
        assertEquals(1, file.writes)
    }

    @Test
    fun `Back with unsaved changes asks, and Cancel stays`() {
        start()
        newScoreWithANote()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Save changes to Untitled score?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(false, compose.activity.isFinishing)
        assertEquals(true, viewModel.state.value.unsaved)
    }

    @Test
    fun `a draft begun before the changes were saved or let go doesn't bring them back`() {
        start()
        newScoreWithANote()
        // Kept, then forgotten at once, as when the app goes into the background just as the score is saved.
        compose.runOnUiThread {
            viewModel.drafts.keepNow()
            viewModel.drafts.clear()
        }
        repeat(SETTLE_STEPS) {
            compose.waitForIdle()
            Thread.sleep(STEP_MS)
        }
        assertNull(store.draft())
    }

    @Test
    fun `a draft kept in the background is recovered the next time, unsaved`() {
        start()
        newScoreWithANote()
        compose.runOnUiThread { viewModel.drafts.keepNow() }
        waitFor { store.draft() != null }
        // As if the app had been closed: a new view model, starting from what was kept.
        val next = EditorViewModel()
        compose.runOnUiThread { next.drafts.attach(store, reopen = { error("no file to reopen") }) }
        waitFor { next.state.value.status.startsWith("Recovered") }
        assertEquals(
            "Recovered unsaved changes to Untitled score, from when SOScore last closed.",
            next.state.value.status,
        )
        // Marked unsaved a moment after it's shown.
        waitFor { next.state.value.unsaved }
        val first = next.state.value.score.parts[0].measures[0].staves[0].events[0]
        assertTrue(first is org.soscore.model.NoteEvent)
    }

    @Test
    fun `a file opened is remembered by its own name`() {
        start()
        compose.runOnUiThread { viewModel.open(Picked("test://song")) }
        status("Opened")
        waitFor { store.lastDocument() != null }
        assertEquals("Song.musicxml", store.lastDocument()?.name)
    }

    @Test
    fun `the file open last time is reopened`() {
        start()
        store.rememberDocument(DocumentStore.Document("test://song", "Song.musicxml"))
        val next = EditorViewModel()
        compose.runOnUiThread { next.drafts.attach(store, reopen = { uri -> Picked(uri) }) }
        waitFor { next.state.value.status.startsWith("Reopened") }
        assertEquals("Song.musicxml", next.state.value.fileName)
        assertNotNull(next.state.value.score.parts.singleOrNull())
    }

    /** A file that counts what's written to it, found again at [uri]. */
    private class Kept(private val name: String, private val uri: String? = null) : ScoreFile {
        var writes = 0
        override val compressed = false

        override fun name() = name

        override fun uri() = uri

        override fun write(bytes: ByteArray) {
            writes++
        }
    }

    /** The file [uri]: a one-measure song. */
    private class Picked(private val uri: String) : PickedFile {
        override fun name() = "Song.musicxml"

        override fun open() = SONG.byteInputStream()

        override fun writable() = Kept("Song.musicxml", uri)

        override fun toString() = uri
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEP_MS = 50L

        /** Long enough for a draft already begun to be written: a second. */
        const val SETTLE_STEPS = 20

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
