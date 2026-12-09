package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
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
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.files.PickedFile
import org.soscore.app.files.ScoreFile
import org.soscore.model.NoteEvent
import org.soscore.model.Step
import org.soscore.musicxml.MusicXmlReader

/**
 * Saving, driven through the File menu and keys: a new score asks where, later saves write straight back, the title
 * marks unsaved changes in words, a file that can't be written offers to save a copy, and saving over a file with
 * content soscore can't show asks first. The system's file picker is stood in for by [FakeFile].
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class SavingFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    /** A file that keeps what's written to it, and fails while [fails] is set. */
    private class FakeFile(private val name: String, override val compressed: Boolean = false) : ScoreFile {
        var fails = false
        val writes = mutableListOf<ByteArray>()

        override fun name() = name

        override fun write(bytes: ByteArray) {
            if (fails) throw IOException("can't write")
            writes += bytes
        }
    }

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        status("New piano score")
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shown(description: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    private fun enterNote(key: Key, says: String) {
        compose.onNodeWithText("Add").performClick()
        keys { pressKey(key) }
        status("Entered. $says")
    }

    private fun firstNote(bytes: ByteArray): Step {
        val score = MusicXmlReader().read(bytes.inputStream()).score
        return (score.parts[0].measures[0].staves[0].events[0] as NoteEvent).notes[0].pitch.step
    }

    @Test
    fun `a new score asks where to save, then saves straight back, and the title marks unsaved changes`() {
        enterNote(Key.C, "C 5")
        shown("Untitled score, unsaved changes")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        compose.waitForIdle()
        val request = assertNotNull(viewModel.state.value.saveAs, "a new score asks where to save it")
        assertEquals("Untitled score.musicxml", request.name)
        val file = FakeFile("Piece.musicxml")
        compose.runOnUiThread { viewModel.saving.saveTo(file) }
        status("Saved Piece.musicxml")
        shown("Piece.musicxml")
        assertEquals(Step.C, firstNote(file.writes.single()))
        // The next save goes straight back to the same file.
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        shown("Piece.musicxml, unsaved changes")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        status("Saved Piece.musicxml")
        assertEquals(2, file.writes.size)
        assertEquals(null, viewModel.state.value.saveAs)
    }

    @Test
    fun `a file that can't be written offers to save a copy`() {
        enterNote(Key.C, "C 5")
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.S) } } }
        compose.waitForIdle()
        val file = FakeFile("Piece.musicxml")
        compose.runOnUiThread { viewModel.saving.saveTo(file) }
        status("Saved Piece.musicxml")
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        file.fails = true
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        status("Couldn't save Piece.musicxml")
        compose.waitForIdle()
        assertNotNull(viewModel.state.value.saveAs, "and asks where to save a copy")
        shown("Piece.musicxml, unsaved changes")
    }

    @Test
    fun `saving over a file with content soscore can't show asks first, and can save a copy instead`() {
        val original = FakeFile("Song.musicxml")
        compose.runOnUiThread { viewModel.open(Picked("Song.musicxml", WITH_TRILL, original)) }
        status("Opened")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        compose.onNodeWithText("Save over Song.musicxml?").assertExists()
        compose.onNodeWithText("Save a copy").performClick()
        compose.waitForIdle()
        assertNotNull(viewModel.state.value.saveAs)
        assertEquals(0, original.writes.size)
        compose.runOnUiThread { viewModel.saving.cancelSaveAs() }
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        compose.onNodeWithText("Save over it").performClick()
        status("Saved Song.musicxml")
        assertEquals(1, original.writes.size)
    }

    @Test
    fun `Export as MIDI writes a MIDI file, leaving the score's own file as it was`() {
        enterNote(Key.C, "C 5")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        compose.waitForIdle()
        compose.runOnUiThread { viewModel.saving.saveTo(FakeFile("Piece.musicxml")) }
        status("Saved Piece.musicxml")
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithContentDescription("Export as MIDI (.mid)").performClick()
        compose.waitForIdle()
        assertEquals("Piece.mid", viewModel.state.value.exportMidi, "it suggests the score's name")
        compose.runOnUiThread { viewModel.midiExport.cancel() }
        status("Not exported")
        compose.runOnUiThread { viewModel.midiExport.ask() }
        val midi = FakeFile("Piece.mid")
        compose.runOnUiThread { viewModel.midiExport.exportTo(midi) }
        status("Exported Piece.mid")
        assertEquals("MThd", String(midi.writes.single().copyOfRange(0, 4)))
        assertEquals(null, viewModel.state.value.exportMidi)
        shown("Piece.musicxml, unsaved changes")
        // A file that can't be written says so.
        val stuck = FakeFile("Stuck.mid").apply { fails = true }
        compose.runOnUiThread { viewModel.midiExport.exportTo(stuck) }
        status("Couldn't export Stuck.mid")
    }

    /** A file picked to open, with [xml] as its contents, saved back to [file]. */
    private class Picked(private val name: String, private val xml: String, private val file: ScoreFile) : PickedFile {
        override fun name() = name

        override fun open() = xml.byteInputStream()

        override fun writable() = file
    }

    private companion object {
        const val TIMEOUT = 10_000L

        /** A one-note song with a trill, which soscore can't show yet. */
        val WITH_TRILL = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Voice</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef></attributes>
                  <note><pitch><step>C</step><octave>5</octave></pitch><duration>4</duration><type>whole</type>
                    <notations><ornaments><trill-mark/></ornaments></notations></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
    }
}
