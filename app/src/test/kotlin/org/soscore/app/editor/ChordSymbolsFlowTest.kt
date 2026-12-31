package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.files.PickedFile
import org.soscore.layout.ElementRef
import org.soscore.model.DirectionContent

/**
 * A lead sheet's chord symbols, as a person reads them: reached with the arrows after the notes at their moment,
 * heard in words, and removed with Delete or their menu, which the keyboard and a long press both open. Entering and
 * changing them is [ChordEntryTest]'s.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class ChordSymbolsFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.runOnUiThread { viewModel.open(LeadSheet) }
        status("Opened")
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits for [condition], asking for the screen's nodes each time, which lets the edits' results come in. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText("")).fetchSemanticsNodes()
        condition()
    }

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    private fun chords() = viewModel.state.value.score.parts[0].measures[0].directions.map {
        it.content as DirectionContent.ChordSymbol
    }

    /** Moves the selection right from the start until it's the chord symbol at [index]. */
    private fun selectChord(index: Int) {
        val id = viewModel.state.value.score.parts[0].measures[0].directions[index].id
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() == ElementRef.DirectionRef(id)) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("Chord symbol $index wasn't reached")
    }

    @Test
    fun `the arrows reach each chord symbol after the note at its moment, heard in words`() {
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() is ElementRef.NoteRef) return@repeat
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        status("C 5, half note, beat 1, measure 1")
        keys { pressKey(Key.DirectionRight) }
        status("chord symbol, C major, beat 1, measure 1")
        keys { pressKey(Key.DirectionRight) }
        status("D 5, half note, beat 3")
        keys { pressKey(Key.DirectionRight) }
        status("chord symbol, B flat half-diminished, over F, beat 3, measure 1")
        keys { pressKey(Key.DirectionLeft) }
        status("D 5, half note, beat 3")
    }

    @Test
    fun `Delete removes a chord symbol, and its menu and actions do too`() {
        selectChord(1)
        val ref = viewModel.state.value.selection.single()
        assertEquals(
            listOf("Remove", "Change chord symbol", "Play from here"),
            viewModel.editing.actionsFor(ref).map { it.label },
        )
        keys { pressKey(Key.Delete) }
        status("Removed chord symbol, B flat half-diminished, over F")
        waitFor { chords().size == 1 }
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }
        waitFor { chords().size == 2 }
        // Its menu, from the keyboard (or a long press), changes it in its field, or removes it.
        selectChord(0)
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        assertEquals(
            listOf("Change chord symbol", "Remove", "Play from here"),
            viewModel.menus.items(ref).map { it.label },
        )
        compose.onNode(hasText("Remove") and hasAnyAncestor(isPopup())).performClick()
        status("Removed chord symbol, C major")
        waitFor { chords().map { it.kind.name } == listOf("HALF_DIMINISHED") }
    }

    /** A lead sheet: C, then B♭m7♭5/F, over a C and a D. */
    private object LeadSheet : PickedFile {
        override fun name() = "Lead sheet.musicxml"

        override fun open() = XML.byteInputStream()
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEPS = 20

        fun note(step: String) =
            "<note><pitch><step>$step</step><octave>5</octave></pitch><duration>2</duration><type>half</type></note>"

        val XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Melody</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef></attributes>
                  <harmony><root><root-step>C</root-step></root><kind>major</kind></harmony>
                  ${note("C")}
                  <harmony><root><root-step>B</root-step><root-alter>-1</root-alter></root>
                    <kind>half-diminished</kind><bass><bass-step>F</bass-step></bass></harmony>
                  ${note("D")}
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
    }
}
