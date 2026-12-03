package org.soscore.render

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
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
import org.soscore.layout.ScoreLayouter
import org.soscore.model.LongScore

/**
 * The continuous view puts a whole score on one page, so the page can hold more symbols than any page of a printed
 * layout: every one of them is a node that's read, to the last.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ROBOLECTRIC_SDK])
class ContinuousNodesTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a long score on one page is read to its last symbol`() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
        shadowOf(manager as AccessibilityManager).setEnabled(true)
        val score = LongScore.create(MEASURES)
        val layout = ScoreLayouter(LayoutOptions(continuous = true)).layout(score)
        val targets = layout.pages.single().hitTargets
        // More than the 16,384 symbols a page once had room for.
        assertTrue(targets.size > OLD_PAGE_LIMIT, "${targets.size} symbols")
        val describer = ScoreDescriber(score)
        lateinit var root: View
        compose.setContent {
            root = LocalView.current
            ScoreView(layout, describer::describe, Modifier.size(400.dp, 800.dp))
        }
        compose.waitForIdle()
        val probe = ScoreNodesProbe(root)
        assertEquals(targets.size, probe.count())
        val last = targets.takeLast(LAST).map { Descriptions.spoken(describer.describe(it.ref)) }
        assertEquals(last, probe.lastDescriptions(LAST))
    }

    private companion object {
        const val MEASURES = 900
        const val OLD_PAGE_LIMIT = 16_384
        const val LAST = 5
    }
}
