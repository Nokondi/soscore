package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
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
import org.soscore.app.files.PickedFile
import org.soscore.layout.ElementRef
import org.soscore.model.NoteEvent
import org.soscore.model.Syllabic

/**
 * A song's lyrics, as a person reads them: reached with the arrows after their notes, each syllable heard with its
 * word, and a verse read back as words with Control Shift L or the syllable's action.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class LyricsFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.runOnUiThread { viewModel.open(Song) }
        status("Opened")
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    /** Moves the selection right from the start until it's [ref]. */
    private fun select(ref: ElementRef) {
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() == ref) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("$ref wasn't reached")
    }

    @Test
    fun `the arrows reach each syllable after its note, heard with its word`() {
        keys { pressKey(Key.MoveHome) }
        repeat(STEPS) {
            if (viewModel.state.value.selection.firstOrNull() is ElementRef.NoteRef) return@repeat
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        status("C 5, quarter note, with lyrics, beat 1, measure 1")
        keys { pressKey(Key.DirectionRight) }
        status("Selected lyric, Glo, in Gloria, verse 1, beat 1, measure 1")
        keys { pressKey(Key.DirectionRight) }
        status("D 5, quarter note, with lyrics, beat 2")
        keys { pressKey(Key.DirectionRight) }
        status("lyric, ri, in Gloria, verse 1, beat 2, measure 1")
    }

    @Test
    fun `Control Shift L reads the verse as words, and the syllable's action does too`() {
        val ri = viewModel.state.value.score.parts[0].measures[0].staves[0].events[1].id
        select(ElementRef.LyricRef(ri, 1))
        status("lyric, ri")
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.L) } } }
        status("Verse 1: Gloria in excelsis Deo")
        val actions = viewModel.editing.actionsFor(ElementRef.LyricRef(ri, 1)).map { it.label }
        assertTrue("Read the verse" in actions, "$actions")
        // And its menu, from the keyboard (or a long press), reading from a later syllable.
        select(ElementRef.LyricRef(viewModel.state.value.score.parts[0].measures[1].staves[0].events[1].id, 1))
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onNodeWithText("Read the verse").performClick()
        status("Verse 1: excelsis Deo")
        // A note without lyrics has nothing to read.
        val rest = viewModel.state.value.score.parts[0].measures[2].staves[0].events.last().id
        select(ElementRef.EventRef(rest))
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.L) } } }
        status(VerseReading.NONE)
        assertEquals(
            false,
            "Read the verse" in viewModel.editing.actionsFor(ElementRef.EventRef(rest)).map { it.label },
        )
    }

    /** Waits for [condition], asking for the screen's nodes each time, which lets the edits' results come in. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText("")).fetchSemanticsNodes()
        condition()
    }

    private fun firstEvents() = viewModel.state.value.score.parts[0].measures[0].staves[0].events.map {
        it as NoteEvent
    }

    @Test
    fun `Delete takes a syllable away, the inspector changes one, and Enter opens the lyrics field on one`() {
        val events = firstEvents()
        select(ElementRef.LyricRef(events[1].id, 1))
        keys { pressKey(Key.Delete) }
        status("Removed the lyric ri")
        waitFor { firstEvents()[1].lyrics.isEmpty() }
        assertEquals(Syllabic.WHOLE, firstEvents()[0].lyrics.single().syllabic, "Glo is a word of its own now")
        // The inspector: "a" is now a word of its own too; made the first syllable of one, then held.
        select(ElementRef.LyricRef(events[2].id, 1))
        compose.onNodeWithContentDescription("Place in word, Whole word").performClick()
        compose.onNodeWithContentDescription("First syllable").performClick()
        status("Changed the lyric")
        waitFor { firstEvents()[2].lyrics.single().syllabic == Syllabic.FIRST }
        compose.onNode(hasText("Held over the notes after it") and isToggleable()).performClick()
        waitFor { firstEvents()[2].lyrics.single().held }
        // Enter on it opens the field, with its text to change.
        keys { pressKey(Key.Enter) }
        status("Lyric, verse 1, under E 5")
        compose.onNode(hasSetTextAction()).assertTextContains("a")
        compose.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Escape) }
        waitFor { viewModel.state.value.lyricEntry == null }
    }

    /** A song: "Gloria in excelsis Deo" over two measures, then a rest. */
    private object Song : PickedFile {
        override fun name() = "Gloria.musicxml"

        override fun open() = XML.byteInputStream()
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val STEPS = 30

        fun note(step: String, syllabic: String, text: String) =
            "<note><pitch><step>$step</step><octave>5</octave></pitch><duration>1</duration><type>quarter</type>" +
                "<lyric number=\"1\"><syllabic>$syllabic</syllabic><text>$text</text></lyric></note>"

        val XML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Voice</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef></attributes>
                  ${note("C", "begin", "Glo")}${note("D", "middle", "ri")}${note("E", "end", "a")}
                  ${note("F", "single", "in")}
                </measure>
                <measure number="2">
                  ${note("G", "begin", "ex")}${note("F", "middle", "cel")}${note("E", "end", "sis")}
                  ${note("D", "begin", "De")}
                </measure>
                <measure number="3">
                  ${note("C", "end", "o")}
                  <note><rest/><duration>3</duration><type>half</type><dot/></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
    }
}
