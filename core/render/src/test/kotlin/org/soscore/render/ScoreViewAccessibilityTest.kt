package org.soscore.render

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/** What assistive technology finds on the score: a node per symbol, with its description and actions. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ROBOLECTRIC_SDK])
class ScoreViewAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    private val note = NoteEvent(ElementId("n"), listOf(Note(Pitch(Step.C, 5))), Duration.WHOLE)
    private val score = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Flute",
                listOf(Measure.singleStaff(ElementId("m"), listOf(note), Clef.TREBLE, time = TimeSignature(4, 4))),
            ),
        ),
    )

    @Test
    fun `a symbol's node offers its custom actions, and performing one runs it`() {
        // The nodes are there while an accessibility service, such as TalkBack, is on.
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
        shadowOf(manager as AccessibilityManager).setEnabled(true)
        val performed = mutableListOf<ElementRef>()
        val describer = ScoreDescriber(score)
        compose.setContent {
            ScoreView(
                layout = ScoreLayouter().layout(score),
                describe = describer::describe,
                modifier = Modifier.size(600.dp, 800.dp),
                actions = { ref ->
                    if (ref is ElementRef.NoteRef) {
                        listOf(
                            ScoreAction("Move up a step") {
                                performed += ref
                            },
                        )
                    } else {
                        emptyList()
                    }
                },
            )
        }
        val node = compose.onNode(hasContentDescription("C 5, whole note, beat 1, measure 1"), useUnmergedTree = true)
        val actions = node.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(listOf("Move up a step"), actions.map { it.label })

        compose.runOnIdle { actions.single().action() }
        assertEquals<List<ElementRef>>(listOf(ElementRef.NoteRef(note.id, 0)), performed)
    }

    @Test
    fun `the input cursor is a node of its own, offering its actions, and activating it places a note`() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
        shadowOf(manager as AccessibilityManager).setEnabled(true)
        val done = mutableListOf<String>()
        val cursor = ScoreCursor(
            measureId = ElementId("m"),
            part = 0,
            staff = 0,
            offset = 0,
            step = 4,
            description = "B 4, beat 1, measure 1, on C 5, whole note",
            actions = listOf(ScoreAction("Next position") { done += "next" }),
            place = { done += "placed" },
        )
        compose.setContent {
            ScoreView(
                layout = ScoreLayouter().layout(score),
                describe = ScoreDescriber(score)::describe,
                modifier = Modifier.size(600.dp, 800.dp),
                cursor = cursor,
            )
        }
        val node = compose.onNode(
            hasContentDescription("Input cursor: B 4, beat 1, measure 1, on C 5, whole note"),
            useUnmergedTree = true,
        )
        val config = node.fetchSemanticsNode().config
        assertEquals(listOf("Next position"), config[SemanticsActions.CustomActions].map { it.label })
        compose.runOnIdle {
            config[SemanticsActions.CustomActions].single().action()
            config[SemanticsActions.OnClick].action?.invoke()
        }
        assertEquals(listOf("next", "placed"), done)
    }
}
