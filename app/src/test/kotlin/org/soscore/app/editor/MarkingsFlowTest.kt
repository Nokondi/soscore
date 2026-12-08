package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.layout.ElementRef
import org.soscore.model.Arpeggio
import org.soscore.model.Glide
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.Step

/**
 * Putting markings on notes, driven as a person would, through the palette's panels and keys, on a tablet-sized
 * screen: arpeggios, glissandos and slides, grace notes, and pedal marks. Each waits for the status line, which
 * screen readers announce, to say what was done.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class MarkingsFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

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

    /** Types on the score, which takes the keys while it has focus, as it does when the editor opens. */
    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    private val firstEvents get() = viewModel.state.value.score.parts[0].measures[0].staves[0].events

    /** Moves the selection right until a note or rest is selected. */
    private fun selectFirstNote() {
        repeat(MAX_STEPS) {
            val selected = viewModel.state.value.selection.firstOrNull()
            if (selected is ElementRef.NoteRef || selected is ElementRef.EventRef) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("No note was reached")
    }

    private val firstArpeggio get() = (firstEvents[0] as NoteEvent).arpeggio

    @Test
    fun `the arpeggios panel rolls a chord, in Add mode by Enter at the cursor, and in Edit mode on the selection`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.E) } }
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        // Add mode: chosen, then placed on the chord at the cursor, moved back to it past the D.
        keys { pressKey(Key.DirectionLeft) }
        keys { pressKey(Key.DirectionLeft) }
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.G) } } }
        compose.onNode(hasContentDescription("Arpeggio") and isToggleable()).performClick()
        status("Arpeggio chosen")
        keys { pressKey(Key.Enter) }
        status("Added arpeggio")
        compose.runOnIdle { assertEquals(Arpeggio.PLAIN, firstArpeggio) }
        keys { pressKey(Key.Escape) }
        status("Placing notes")
        // Edit mode: the panel shows the chord's, and another replaces it.
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        compose.onNodeWithContentDescription("Arpeggios and glissandos…").performClick()
        compose.onNode(hasContentDescription("Arpeggio") and isToggleable()).assertIsOn()
        compose.onNode(hasContentDescription("Arpeggio down") and isToggleable()).assertIsOff().performClick()
        status("Added arpeggio down")
        compose.runOnIdle { assertEquals(Arpeggio.DOWN, firstArpeggio) }
        assertTrue("arpeggio down" in viewModel.describe(viewModel.state.value.selection.first()))
        val actions = viewModel.editing.actionsFor(viewModel.state.value.selection.first()).map { it.label }
        assertTrue("Remove arpeggio" in actions && "Arpeggios and glissandos…" in actions, actions.toString())
        // A single note is refused, saying why: the D, past the chord's notes, which the arrows visit one by one.
        val chord = firstEvents[0].id
        repeat(MAX_STEPS) {
            if ((viewModel.state.value.selection.first() as? ElementRef.NoteRef)?.eventId == chord) {
                keys { pressKey(Key.DirectionRight) }
                compose.waitForIdle()
            }
        }
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.G) } } }
        compose.onNode(hasContentDescription("Arpeggio up") and isToggleable()).performClick()
        status("Only a chord can have an arpeggio")
    }

    @Test
    fun `the panel's glissando goes from a note to the next, a slide replaces it, and the same again takes it off`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { pressKey(Key.G) }
        status("Entered. G 4")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.G) } } }
        compose.onNode(hasContentDescription("Glissando") and isToggleable()).assertIsOff().performClick()
        status("Added glissando")
        compose.runOnIdle { assertEquals(Glide.GLISSANDO, (firstEvents[0] as NoteEvent).glide) }
        assertEquals(
            "C 5, quarter note, glissando to G 4, beat 1, measure 1",
            viewModel.describe(viewModel.state.value.selection.first()),
        )
        compose.onNodeWithContentDescription("Arpeggios and glissandos…").performClick()
        compose.onNode(hasContentDescription("Glissando") and isToggleable()).assertIsOn()
        compose.onNode(hasContentDescription("Slide") and isToggleable()).performClick()
        status("Added slide")
        val actions = viewModel.editing.actionsFor(viewModel.state.value.selection.first()).map { it.label }
        assertTrue("Remove glissando or slide" in actions, actions.toString())
        compose.onNodeWithContentDescription("Arpeggios and glissandos…").performClick()
        compose.onNode(hasContentDescription("Slide") and isToggleable()).performClick()
        status("Removed the slide")
        compose.runOnIdle { assertEquals(null, (firstEvents[0] as NoteEvent).glide) }
    }

    @Test
    fun `the grace notes panel adds one before the note, which the arrows move and Delete removes`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
        compose.onNodeWithContentDescription("Acciaccatura").performClick()
        status("Added acciaccatura")
        keys { pressKey(Key.DirectionUp) }
        status("Moved up a step")
        val grace = viewModel.state.value.selection.single()
        assertEquals("acciaccatura, D 5, before C 5, beat 1, measure 1", viewModel.describe(grace))
        keys { pressKey(Key.Delete) }
        status("Removed the acciaccatura")
        compose.runOnIdle { assertEquals(emptyList(), (firstEvents[0] as NoteEvent).graces) }
    }

    @Test
    fun `the inspector changes a grace note's pitch and removes it, without a keyboard`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        status("Entered. C 5")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
        compose.onNodeWithContentDescription("Acciaccatura").performClick()
        status("Added acciaccatura")
        compose.onNodeWithContentDescription("Octave, 5").performClick()
        compose.onNodeWithContentDescription("4").performClick()
        status("Changed to C 4")
        // The palette's accidentals work on it, as on a note.
        compose.onNodeWithContentDescription("Sharp").performClick()
        status("Made sharp")
        compose.onNodeWithContentDescription("Accidental, Sharp").performClick()
        compose.onNodeWithContentDescription("Double flat").performClick()
        status("Changed to C double flat 4")
        compose.runOnIdle {
            val event = firstEvents[0] as NoteEvent
            assertEquals(listOf(Pitch(Step.C, 4, Pitch.DOUBLE_FLAT)), event.graces.single().pitches)
            assertEquals(Pitch(Step.C, 5), event.notes.single().pitch)
        }
        compose.onNodeWithText("Remove grace note").performClick()
        status("Removed the acciaccatura")
        compose.runOnIdle { assertEquals(emptyList(), (firstEvents[0] as NoteEvent).graces) }
    }

    @Test
    fun `the pedal panel puts a pedal under the note, which Alt Shift right lengthens`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        status("Entered. C 5")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.P) } } }
        compose.onNodeWithContentDescription("pedal, with Ped. and a line").performClick()
        status("Added. pedal, beat 1, measure 1")
        assertEquals(1, viewModel.state.value.score.parts[0].measures[0].directions.size)
        keys { withKeyDown(Key.AltLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } } }
        status("Lengthened")
        val undo = viewModel.state.value.undoName
        assertEquals("Lengthen pedal", undo)
        // Its menu, opened by a long press or Shift F10, does the same without a keyboard.
        val ref = viewModel.state.value.selection.single()
        assertEquals(
            listOf("Lengthen pedal", "Shorten pedal", "Remove", "Play from here"),
            viewModel.menus.items(ref).map { it.label },
        )
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onNodeWithText("Shorten pedal").performClick()
        status("Shortened")
        assertEquals("Shorten pedal", viewModel.state.value.undoName)
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val MAX_STEPS = 20
    }
}
