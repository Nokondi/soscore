package org.soscore.render

import androidx.compose.ui.geometry.Offset
import org.soscore.layout.HitTarget
import org.soscore.layout.ScoreLayout

/**
 * Result of a tap on the score: which page, where on it (in staff spaces), and what was hit; and where on the view
 * it was, in pixels ([screen]), for showing a menu there.
 */
data class ScoreTap(
    val pageIndex: Int,
    val x: Float,
    val y: Float,
    val hit: HitTarget?,
    val screen: Offset = Offset.Zero,
)

/**
 * Something that can be done to a symbol, offered to assistive technology as a custom action on it, named by
 * [label] ("Move up a step"). TalkBack lists these in its actions menu, and Switch Access offers them too.
 */
class ScoreAction(val label: String, val perform: () -> Unit)

/** What was tapped at [pos]. Every symbol's tap area is at least [minTargetPx] screen pixels each way. */
internal fun hitTest(layout: ScoreLayout, state: ScoreViewState, pos: Offset, minTargetPx: Float): ScoreTap? {
    val x = (pos.x - state.offset.x) / state.scale
    val yAll = (pos.y - state.offset.y) / state.scale
    layout.pages.forEachIndexed { i, page ->
        val y = yAll - pageTop(layout, i)
        if (x in 0f..page.width && y in 0f..page.height) {
            // state.scale is pixels per staff space.
            return ScoreTap(i, x, y, page.hitTest(x, y, minTargetSize = minTargetPx / state.scale), pos)
        }
    }
    return null
}
