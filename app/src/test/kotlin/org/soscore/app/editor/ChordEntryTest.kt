package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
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
import org.soscore.layout.ChordTyping
import org.soscore.layout.ElementRef
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.NoteValue

/**
 * Entering chord symbols as a person would, with the keyboard and the field's buttons: `Ctrl+K` opens a field above
 * the selected note, a chord is typed as it's written, `Space` goes to the next beat and `Shift+Space` back, and a
 * name that can't be read is refused, saying what was understood. Each move is said on the status line, which screen
 * readers announce.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class ChordEntryTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.runOnUiThread { viewModel.open(Sheet) }
        status("Opened")
    }

    private fun status(text: String) = try {
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("Waited for: $text. The status is: ${viewModel.state.value.status}", e)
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

    private val field get() = compose.onNode(
        hasSetTextAction() and hasContentDescription("Chord symbol, ", substring = true),
    )

    private fun type(text: String) {
        field.performTextInput(text)
        compose.waitForIdle()
    }

    /** The chord symbols of the first measure, as typed, by their ticks. */
    private fun chords(measure: Int = 0) = viewModel.state.value.score.parts[0].measures[measure].directions.map {
        it.offset to ChordTyping.typed(it.content as ChordSymbol)
    }

    private val q = NoteValue.QUARTER.ticks

    /** Selects the first note, with the arrows. */
    private fun selectFirstNote() {
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() is ElementRef.NoteRef) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("No note was reached")
    }

    @Test
    fun `Control K opens the field on the note, and Space enters a chord symbol a beat at a time`() {
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        status("Chord symbol, beat 1, measure 1. Type a chord")
        field.assertIsFocused()
        // The chord symbol there, to change.
        field.assertTextContains("C")
        field.performTextClearance()
        type("Bbm7b5/F")
        type(" ")
        status("Changed to chord symbol, B flat half-diminished, over F. Beat 2, measure 1")
        // A beat within the half note: nothing there, and nothing typed, moves on.
        type(" ")
        status("Beat 3, measure 1")
        type("G7")
        type(" ")
        status("Added chord symbol, G seven. Beat 4, measure 1")
        waitFor { chords() == listOf(0 to "Bbm7b5/F", 2 * q to "G7") }
        // Back a beat, to the G7, which is there to change.
        field.performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Spacebar) } }
        status("Beat 3, measure 1")
        field.assertTextContains("G7")
        type("#9")
        field.performKeyInput { pressKey(Key.Enter) }
        status("Changed to chord symbol, G seven, sharp nine")
        waitFor { viewModel.state.value.chordEntry == null && chords() == listOf(0 to "Bbm7b5/F", 2 * q to "G7#9") }
    }

    @Test
    fun `a name that can't be read is refused, saying what was understood, and the field stays`() {
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        status("Chord symbol, beat 1, measure 1")
        type("m7x")
        type(" ")
        status("I can read C minor seven, but not \"x\". Try Cm7.")
        assertEquals(0, viewModel.state.value.chordEntry?.place?.tick)
        // Escape leaves it as it was.
        field.performKeyInput { pressKey(Key.Escape) }
        status("Left as it was.")
        waitFor { viewModel.state.value.chordEntry == null }
        assertEquals(listOf(0 to "C"), chords())
    }

    @Test
    fun `the field's buttons work without a keyboard, and nothing typed takes a chord symbol away`() {
        selectFirstNote()
        // The note's action, as TalkBack and Switch Access offer it.
        viewModel.editing.actionsFor(viewModel.state.value.selection.single()).single {
            it.label == ADD_CHORD
        }.perform()
        status("Chord symbol, beat 1, measure 1")
        field.performTextClearance()
        compose.onNodeWithText("Next beat").performClick()
        status("Removed chord symbol, C major. Beat 2, measure 1")
        compose.onNodeWithText("Next beat").performClick()
        compose.onNodeWithText("Next beat").performClick()
        compose.onNodeWithText("Next beat").performClick()
        status("Beat 1, measure 2")
        type("A")
        compose.onNodeWithText("Previous beat").performClick()
        status("major. Beat 4, measure 1")
        compose.onNodeWithText("Done").performClick()
        status("Chord symbols done")
        waitFor { chords() == emptyList<Pair<Int, String>>() && chords(1) == listOf(0 to "A") }
    }

    @Test
    fun `Enter on a chord symbol opens the field on it, and the inspector changes it by its name`() {
        selectFirstNote()
        keys { pressKey(Key.DirectionRight) }
        status("chord symbol, C major")
        // The inspector, by touch.
        compose.onNode(hasSetTextAction()).assertTextContains("C").performTextReplacement("Dm7")
        compose.onNodeWithText("Change chord symbol").performClick()
        status("Changed to chord symbol, D minor seven")
        waitFor { chords() == listOf(0 to "Dm7") }
        compose.onNode(hasSetTextAction()).performTextReplacement("Dx")
        compose.onNodeWithText("Change chord symbol").performClick()
        status("I can read D major, but not \"x\". Try D.")
        keys { pressKey(Key.Enter) }
        status("Chord symbol, beat 1, measure 1. Type a chord")
        field.performKeyInput { pressKey(Key.Escape) }
        waitFor { viewModel.state.value.chordEntry == null }
    }

    @Test
    fun `the inspector's buttons open the chord symbols and lyrics fields at the selected note`() {
        selectFirstNote()
        compose.onNodeWithText(ADD_CHORD).performScrollTo().performClick()
        status("Chord symbol, beat 1, measure 1. Type a chord")
        field.assertIsFocused()
        field.performKeyInput { pressKey(Key.Escape) }
        waitFor { viewModel.state.value.chordEntry == null }
        selectFirstNote()
        compose.onNodeWithText(ADD_LYRICS).performScrollTo().performClick()
        waitFor { viewModel.state.value.lyricEntry != null }
    }

    @Test
    fun `a chord written in the notes is suggested, and the Down arrow or its button puts it in the field`() {
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        status("Chord symbol, beat 1, measure 1")
        // Eight beats on, to measure 3's chord of G, B, D and F; single notes suggest nothing on the way.
        repeat(EIGHT) { type(" ") }
        status("Beat 1, measure 3. Suggested from the notes: G seven. Down arrow to use it")
        field.performKeyInput { pressKey(Key.DirectionDown) }
        status("G seven. Enter or Space to keep it.")
        field.assertTextContains("G7")
        type("/B")
        field.performKeyInput { pressKey(Key.Enter) }
        status("Added chord symbol, G seven, over B")
        waitFor { viewModel.state.value.chordEntry == null && chords(2) == listOf(0 to "G7/B") }
        // By touch, the suggestion's button, named in words for screen readers.
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.K) } }
        status("Chord symbol, beat 1, measure 3")
        field.performTextClearance()
        compose.onNodeWithText("Previous beat").performClick()
        status("Removed chord symbol, G seven, over B. Beat 4, measure 2")
        // The chord held through beat 2 isn't suggested again; at beat 1, with no chord symbol now, it is.
        compose.onNodeWithText("Next beat").performClick()
        status("Beat 1, measure 3. Suggested from the notes: G seven")
        compose.onNodeWithContentDescription("Use the suggested chord, G seven").assertTextContains("Use G7")
            .performClick()
        field.assertTextContains("G7")
        compose.onNodeWithText("Next beat").performClick()
        status("Added chord symbol, G seven. Beat 2, measure 3")
        assertEquals(null, viewModel.state.value.chordEntry?.suggestion)
        compose.onNodeWithText("Done").performClick()
        waitFor { viewModel.state.value.chordEntry == null && chords(2) == listOf(0 to "G7") }
    }

    private object Sheet : PickedFile {
        override fun name() = "Sheet.musicxml"

        override fun open() = XML.byteInputStream()
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEPS = 20
        const val EIGHT = 8

        /** C, D and E, with a C chord symbol at the start, then a chord of G, B, D and F. */
        val XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Melody</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef></attributes>
                  <harmony><root><root-step>C</root-step></root><kind>major</kind></harmony>
                  <note><pitch><step>C</step><octave>5</octave></pitch><duration>2</duration><type>half</type></note>
                  <note><pitch><step>D</step><octave>5</octave></pitch><duration>2</duration><type>half</type></note>
                </measure>
                <measure number="2">
                  <note><pitch><step>E</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>
                </measure>
                <measure number="3">
                  <note><pitch><step>G</step><octave>4</octave></pitch><duration>4</duration><type>whole</type></note>
                  <note><chord/><pitch><step>B</step><octave>4</octave></pitch><duration>4</duration><type>whole</type></note>
                  <note><chord/><pitch><step>D</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>
                  <note><chord/><pitch><step>F</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
    }
}
