package org.soscore.render

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.soscore.layout.Descriptions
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
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/** What assistive technology finds on the score: a node per symbol, in reading order, with its actions. */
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

    private lateinit var root: View

    private fun show(
        shown: Score = score,
        cursor: ScoreCursor? = null,
        onTap: (ScoreTap) -> Unit = {},
        actions: (ElementRef) -> List<ScoreAction> = { emptyList() },
    ) {
        // As while an accessibility service, such as TalkBack, is on.
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
        shadowOf(manager as AccessibilityManager).setEnabled(true)
        compose.setContent {
            root = LocalView.current
            ScoreView(
                layout = ScoreLayouter().layout(shown),
                describe = ScoreDescriber(shown)::describe,
                modifier = Modifier.size(600.dp, 800.dp),
                cursor = cursor,
                onTap = onTap,
                actions = actions,
            )
        }
        compose.waitForIdle()
    }

    @Test
    fun `every symbol is a node, read in reading order`() {
        show()
        val describe = ScoreDescriber(score)::describe
        val probe = ScoreNodesProbe(root)
        assertEquals(ScoreLayouter().layout(score).navigationOrder.map(describe), probe.descriptions())
        // Each node also names the one before it, so TalkBack keeps this order rather than going by position.
        val ids = probe.all().map { it.first }
        assertEquals(listOf(null) + ids.dropLast(1), probe.links().map { it.second })
    }

    @Test
    fun `a later line is read from its staff's name, then its reminder clef, then its music`() {
        val rests = (1..40).map { RestEvent(ElementId("r$it"), Duration.WHOLE, fullMeasure = true) }
        val long = Score(
            ScoreMetadata(),
            listOf(
                Part(
                    ElementId("p"),
                    "Flute",
                    rests.mapIndexed { i, r ->
                        val first = i == 0
                        Measure.singleStaff(
                            ElementId("m$i"),
                            listOf(r),
                            Clef.TREBLE.takeIf { first },
                            time = TimeSignature(4, 4).takeIf { first },
                        )
                    },
                ),
            ),
        )
        show(long)
        val read = ScoreNodesProbe(root).descriptions()
        val lines = read.withIndex().filter { it.value.startsWith("Flute") }.map { it.index }
        assertTrue(lines.size > 1, "more than one line in view: $read")
        assertEquals("reminder, treble clef, measure 1", read[lines[1] + 1])
        assertTrue(read[lines[1] + 2].startsWith("measure rest"), read[lines[1] + 2])
    }

    @Test
    fun `a symbol's node selects it, and offers its custom actions, and performing one runs it`() {
        val performed = mutableListOf<ElementRef>()
        val tapped = mutableListOf<ElementRef?>()
        show(onTap = { tapped += it.hit?.ref }) { ref ->
            if (ref is ElementRef.NoteRef) listOf(ScoreAction("Move up a step") { performed += ref }) else emptyList()
        }
        val probe = ScoreNodesProbe(root)
        val (id, node) = probe.node("C 5, whole note, beat 1, measure 1")
        assertEquals(listOf("Move up a step"), probe.customActions(node))
        assertTrue(node.isClickable && node.isLongClickable)

        compose.runOnIdle { probe.perform(id, "Move up a step") }
        assertEquals<List<ElementRef>>(listOf(ElementRef.NoteRef(note.id, 0)), performed)
        compose.runOnIdle { probe.perform(id, AccessibilityNodeInfoCompat.ACTION_CLICK) }
        assertEquals<List<ElementRef?>>(listOf(ElementRef.NoteRef(note.id, 0)), tapped)
    }

    @Test
    fun `the input cursor is read first, offering its actions, and activating it places a note`() {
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
        show(cursor = cursor)
        val probe = ScoreNodesProbe(root)
        val (id, node) = probe.all().first()
        assertEquals("Input cursor: B 4, beat 1, measure 1, on C 5, whole note", node.contentDescription.toString())
        assertEquals(listOf("Next position"), probe.customActions(node))
        compose.runOnIdle {
            probe.perform(id, "Next position")
            probe.perform(id, AccessibilityNodeInfoCompat.ACTION_CLICK)
        }
        assertEquals(listOf("next", "placed"), done)
    }

    @Test
    fun `the cursor's actions name a sign chosen as text spoken as descriptions are, A 4 as the letter`() {
        val cursor = ScoreCursor(
            measureId = ElementId("m"),
            part = 0,
            staff = 0,
            offset = 0,
            step = 4,
            description = "B 4, beat 1, measure 1, on C 5, whole note",
            actions = listOf(ScoreAction("Place A 4 here") {}),
            place = {},
            placing = "A 4",
        )
        show(cursor = cursor)
        val probe = ScoreNodesProbe(root)
        val node = probe.all().first().second
        assertEquals(listOf(Descriptions.spoken("Place A 4 here")), probe.customActions(node))
        val click = node.actionList.single { it.id == AccessibilityNodeInfoCompat.ACTION_CLICK }
        assertEquals(Descriptions.spoken("place A 4"), click.label.toString())
        assertTrue('​' in click.label, "the letter A marked, so it isn't read as the word")
    }
}
