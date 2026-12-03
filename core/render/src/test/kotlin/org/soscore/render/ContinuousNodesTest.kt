package org.soscore.render

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
import org.soscore.layout.LayoutOptions
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.LongScore
import org.soscore.model.Score

/**
 * The continuous view puts a whole score on one page, thousands of symbols: only those near the view are nodes, read
 * a stretch at a time, each staff from its name, and every symbol can be reached by scrolling, to the last.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ROBOLECTRIC_SDK])
class ContinuousNodesTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var root: View
    private lateinit var state: ScoreViewState

    private fun show(score: Score): ScoreLayout {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
        shadowOf(manager as AccessibilityManager).setEnabled(true)
        val layout = ScoreLayouter(LayoutOptions(continuous = true)).layout(score)
        val describer = ScoreDescriber(score)
        compose.setContent {
            root = LocalView.current
            state = rememberScoreViewState()
            ScoreView(layout, describer::describe, Modifier.size(400.dp, 800.dp), state = state)
        }
        compose.waitForIdle()
        return layout
    }

    /** Scrolls the view across the one line, to [fraction] of the way along it. */
    private fun scrollTo(layout: ScoreLayout, fraction: Float) {
        compose.runOnIdle {
            val x = layout.pages.single().width * state.scale * fraction
            state.offset = Offset(-x, state.offset.y)
        }
        compose.waitForIdle()
    }

    @Test
    fun `a long score on one page is read near the view, and to its last symbol`() {
        val score = LongScore.create(LONG)
        val layout = show(score)
        val targets = layout.pages.single().hitTargets
        // More than the 16,384 symbols a page once had room for, of which a few hundred are nodes at a time.
        assertTrue(targets.size > OLD_PAGE_LIMIT, "${targets.size} symbols")
        assertTrue(ScoreNodesProbe(root).count() < MOST_NODES, "${ScoreNodesProbe(root).count()} nodes")

        scrollTo(layout, 1f)
        val describe = ScoreDescriber(score)::describe
        val last = targets.takeLast(LAST).map { Descriptions.spoken(describe(it.ref)) }
        assertEquals(last, ScoreNodesProbe(root).lastDescriptions(LAST))
    }

    @Test
    fun `a stretch far into the score is read staff by staff, each from its name and its measures`() {
        val layout = show(LongScore.create(SHORTER))
        scrollTo(layout, MIDDLE)
        val read = ScoreNodesProbe(root).descriptions()
        val names = read.filter { it.startsWith("Violin") || it.startsWith("Piano") }
        assertEquals(
            listOf("Violin", "Piano, upper staff", "Piano, lower staff"),
            names.map {
                it.substringBefore(", measure")
            },
        )
        // Each names the stretch's measures, far from the score's start.
        assertTrue(names.all { it.contains("measures") && !it.contains("measures 1 to") }, names.toString())
        // And each staff's symbols follow its name.
        val violin = read.indexOf(names[0])
        val upper = read.indexOf(names[1])
        assertTrue(violin == 0 && upper > violin + 1, read.take(upper + 1).toString())
    }

    private companion object {
        const val LONG = 900
        const val SHORTER = 200
        const val OLD_PAGE_LIMIT = 16_384
        const val MOST_NODES = 1_000
        const val LAST = 5
        const val MIDDLE = 0.5f
    }
}
