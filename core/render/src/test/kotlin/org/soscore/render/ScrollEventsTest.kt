package org.soscore.render

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import java.time.Duration
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayouter
import org.soscore.model.LongScore

/**
 * Scrolling a long score with TalkBack on tells it little: a few events as pages come and go, not one for each
 * symbol. With a Compose node per symbol, Compose sent an event for every one laid out, a few hundred a page, which
 * TalkBack couldn't keep up with on a Galaxy Tab S7: it froze for seconds.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [ROBOLECTRIC_SDK])
class ScrollEventsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `scrolling through pages sends a few events, and the nodes follow the pages in view`() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.ACCESSIBILITY_SERVICE)
            as AccessibilityManager
        // As TalkBack: a service, exploring by touch. (A UI Automator connection alone doesn't count for Compose.)
        val shadow = shadowOf(manager)
        shadow.setEnabled(true)
        shadow.setTouchExplorationEnabled(true)
        shadow.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        val score = LongScore.create(MEASURES)
        val layout = ScoreLayouter().layout(score)
        val describer = ScoreDescriber(score)
        lateinit var state: ScoreViewState
        lateinit var root: View
        compose.setContent {
            root = LocalView.current
            state = rememberScoreViewState()
            ScoreView(
                layout = layout,
                describe = describer::describe,
                modifier = Modifier.size(1280.dp, 800.dp),
                state = state,
            )
        }
        settle()
        val firstPage = ScoreNodesProbe(root).descriptions()
        val before = shadow.sentAccessibilityEvents.size

        compose.mainClock.autoAdvance = false
        repeat(FRAMES) {
            compose.runOnUiThread { state.scrollBy(Offset(0f, STEP_PX)) }
            compose.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME_MS))
        }
        settle()

        val changes = shadow.sentAccessibilityEvents.drop(before)
            .count { it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
        // Several pages went by, which sent a few hundred events each before.
        assertTrue(changes <= MAX_CHANGES, "$changes content changes while scrolling")
        val now = ScoreNodesProbe(root).descriptions()
        assertTrue(now.isNotEmpty() && now != firstPage, "the nodes are those of the pages now in view")
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(SETTLE_MS)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(SETTLE_MS))
        compose.waitForIdle()
    }

    private companion object {
        const val MEASURES = 60
        const val FRAMES = 120
        const val FRAME_MS = 16L
        const val STEP_PX = 15f
        const val SETTLE_MS = 2000L
        const val MAX_CHANGES = 40
    }
}
