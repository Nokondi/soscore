package org.soscore.app.newscore

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import kotlin.test.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.app.editor.EditorScreen
import org.soscore.app.editor.EditorViewModel
import org.soscore.model.DirectionContent
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature

/**
 * The New Score form, from the editor's File menu, filled in through its labelled controls as a person would: the
 * score it makes; a wrong field said and the score kept; and Cancel keeping the score shown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class NewScoreFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        openForm()
        compose.onNodeWithText("Create score").performClick()
        shows("New piano score, 16 empty measures.")
    }

    private fun openForm() {
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        shows("Add instrument")
    }

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun type(label: String, text: String) =
        compose.onNode(hasSetTextAction() and hasText(label, substring = true)).performTextReplacement(text)

    @Test
    fun `the form makes the score it describes`() {
        openForm()
        type("Title", "Duet")
        type("Composer", "A. Composer")
        // An only instrument can't be moved or removed, so its buttons aren't offered (nor shown dimmed).
        compose.onAllNodes(hasContentDescription("Piano", substring = true) and hasClickAction()).assertCountEquals(0)
        compose.onNodeWithText("Add instrument").performClick()
        compose.onNodeWithContentDescription("Violin, treble clef").performClick()
        shows("Instruments, from the top: Piano and Violin.")
        compose.onNodeWithContentDescription("Move up, Violin").performClick()
        shows("Instruments, from the top: Violin and Piano.")
        // Each of the two now offers what it can do: Violin, at the top, can't move up; Piano can't move down.
        compose.onAllNodesWithContentDescription("Move up, Violin").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Move down, Piano").assertCountEquals(0)
        compose.onNodeWithContentDescription("Remove, Piano").assertExists()
        compose.onNode(hasContentDescription("Key signature, C major or A", substring = true)).performClick()
        compose.onNodeWithText("D major or B minor: 2 sharps").performClick()
        compose.onNodeWithContentDescription("Time signature, 4 over 4").performClick()
        compose.onNodeWithText("6/8").performClick()
        type("Tempo text", "Allegro")
        type("Speed, in dotted quarter notes", "100")
        type("Number of measures", "8")
        compose.onNodeWithText("Create score").performClick()
        shows("New score, Duet, for violin and piano, 8 empty measures.")

        val score = viewModel.state.value.score
        assertEquals("Duet", score.metadata.title)
        assertEquals("A. Composer", score.metadata.composer)
        assertEquals(listOf("Violin", "Piano"), score.parts.map { it.name })
        assertEquals(8, score.parts[0].measures.size)
        assertEquals(KeySignature(2), score.parts[1].measures[0].key)
        assertEquals(TimeSignature(6, 8), score.parts[1].measures[0].time)
        val tempo = score.parts[0].measures[0].directions.single().content as DirectionContent.Tempo
        assertEquals("Allegro", tempo.text)
        assertEquals(100, tempo.perMinute)
    }

    @Test
    fun `a wrong number of measures is said, and the score shown is kept`() {
        openForm()
        type("Number of measures", "0")
        compose.onNodeWithText("Create score").performClick()
        shows("The number of measures must be from 1 to 999.")
        assertEquals(16, viewModel.state.value.score.parts.single().measures.size)
        type("Number of measures", "4")
        compose.onNodeWithText("Create score").performClick()
        shows("New piano score, 4 empty measures.")
    }

    @Test
    fun `Cancel closes the form and keeps the score shown`() {
        openForm()
        type("Number of measures", "4")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntil(TIMEOUT) { !viewModel.state.value.choosingNew }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasText("Add instrument")).fetchSemanticsNodes().size)
        assertEquals(16, viewModel.state.value.score.parts.single().measures.size)
    }

    private companion object {
        const val TIMEOUT = 10_000L
    }
}
