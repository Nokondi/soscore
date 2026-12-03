package org.soscore.render

import kotlin.math.abs
import kotlin.math.floor
import org.soscore.layout.ElementRef
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

/**
 * The part of the score whose symbols are accessibility nodes: about a screen's width and height around the view each
 * way, so that the nodes are a few hundred, whatever the score's length. A long score in the continuous view is one
 * page holding thousands of symbols, and that many nodes at once kept TalkBack busy for minutes. The reach moves in
 * half-screen steps, so scrolling changes the nodes only now and then, each time with one event.
 *
 * [area] is in staff spaces: across the pages, and down through them all, each page starting at [pageTop]. [pages] are
 * the pages it reaches.
 */
internal data class Reach(val pages: List<Int>, val area: Rect) {
    /** The reach on page [page], in that page's own staff spaces. */
    fun on(layout: ScoreLayout, page: Int): Rect {
        val top = pageTop(layout, page)
        return Rect(area.left, area.top - top, area.right, area.bottom - top)
    }

    companion object {
        val NONE = Reach(emptyList(), Rect(0f, 0f, 0f, 0f))

        /** The reach around the view [state] shows of [layout]. */
        fun of(layout: ScoreLayout, state: ScoreViewState): Reach {
            if (state.scale == 0f || state.viewSize.width == 0 || state.viewSize.height == 0) return NONE
            val width = state.viewSize.width / state.scale
            val height = state.viewSize.height / state.scale
            val left = snapped(-state.offset.x / state.scale, width / 2)
            val top = snapped(-state.offset.y / state.scale, height / 2)
            val area = Rect(left - width, top - height, left + 2 * width, top + 2 * height)
            val pages = layout.pages.indices.filter { i ->
                val pageTop = pageTop(layout, i)
                pageTop < area.bottom && pageTop + layout.pages[i].height > area.top
            }
            return Reach(pages, area)
        }

        private fun snapped(value: Float, step: Float): Float = floor(value / step) * step
    }
}

/** Whether this rectangle and [other] overlap. */
internal fun Rect.meets(other: Rect): Boolean =
    left <= other.right && other.left <= right && top <= other.bottom && other.top <= bottom

/**
 * A staff's name, read at the start of a stretch of the score within reach whose line starts out of reach, as a
 * heading, as each line's name is: "Violin, measures 12 to 20". In the continuous view the score is one line, whose
 * names are drawn only at its very start, so without these a stretch far into it wouldn't say whose music it is.
 * Made from the line's own name, the target [labelIndex] on page [page]; null if it can't be.
 */
internal fun stretchLabel(c: NodeContent, page: Int, labelIndex: Int): ScoreNode? {
    val target = c.layout.pages.getOrNull(page)?.hitTargets?.getOrNull(labelIndex) ?: return null
    val label = target.ref as? ElementRef.StaffRef ?: return null
    val area = c.reach.on(c.layout, page)
    val system = c.layout.pages[page].systems.firstOrNull { target.bounds.top in it.top..it.bottom } ?: return null
    val staff = system.staves.firstOrNull { abs(it.top - target.bounds.top) < SAME_PLACE } ?: return null
    val measures = system.measures.filter { it.right >= area.left && it.left <= area.right }
    if (measures.isEmpty()) return null
    val stretch = label.copy(firstMeasureId = measures.first().measureId, lastMeasureId = measures.last().measureId)
    // At the left of the screen, beside the staff, where its name would be.
    val screenLeft = maxOf(0f, -c.state.offset.x / c.state.scale)
    val bounds = Rect(screenLeft, staff.top, screenLeft + c.minTargetPx / c.state.scale, staff.bottom)
    return ScoreNode(
        description = c.text.describe(stretch),
        bounds = c.state.toScreen(c.layout, page, bounds),
        heading = true,
    )
}

/** How near, in staff spaces, a label's top and its staff's are: the same place. */
private const val SAME_PLACE = 0.01f
