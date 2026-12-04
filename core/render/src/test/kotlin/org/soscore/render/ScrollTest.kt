package org.soscore.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.layout.PageLayout
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

class ScrollTest {
    private val page = PageLayout(width = 100f, height = 140f, emptyList(), emptyList(), emptyList())
    private val layout = ScoreLayout(listOf(page, page))

    /** A 1000 x 800 pixel view, fitted to the page width, then zoomed in around its centre. */
    private fun zoomedIn(): ScoreViewState = ScoreViewState().apply {
        viewSize = IntSize(1000, 800)
        fitWidth(layout)
        zoomBy(3f, Offset(500f, 400f))
    }

    @Test
    fun `content that fits offers no scrolling`() {
        assertEquals(ScrollAxis(0f, 0f), ScrollAxis.of(offset = 30f, length = 940f, margin = 0f, view = 1000f))
        val fitted = ScoreViewState().apply {
            viewSize = IntSize(1000, 800)
            fitWidth(layout)
        }
        assertEquals(0f, fitted.horizontalScroll(layout).max, "a fitted page needs no left or right scrolling")
        assertEquals(0f, fitted.verticalScroll(layout).value, "a fitted score starts at the top")
        assertTrue(fitted.verticalScroll(layout).max > 0f)
    }

    @Test
    fun `fitting the continuous view's long line to the height starts at its left end, and scrolls sideways`() {
        val line = ScoreLayout(listOf(PageLayout(width = 2000f, height = 40f, emptyList(), emptyList(), emptyList())))
        val state = ScoreViewState().apply { viewSize = IntSize(1000, 800) }
        // Fitted to the height, it would be 18.8 px a staff space: held to the largest asked for.
        state.fitHeight(line, maxScale = 12f)
        assertEquals(12f, state.scale)
        assertEquals(0f, state.offset.x)
        assertEquals((800f - 40f * 12f) / 2f, state.offset.y, 0.01f)
        assertEquals(0f, state.horizontalScroll(line).value)
        assertEquals(2000f * 12f - 1000f, state.horizontalScroll(line).max, 0.01f)
        // A short line, too, fits its height: here, at 18.8 px a staff space.
        state.fitHeight(line, maxScale = 40f)
        assertEquals(800f * ScoreViewState.FIT_WIDTH_FRACTION / 40f, state.scale, 0.01f)
    }

    @Test
    fun `scroll value counts from the content's leading edge, margin included`() {
        // Content 3000 px long, scrolled so its start is 1200 px above the view's start.
        assertEquals(
            ScrollAxis(1200f, 2000f),
            ScrollAxis.of(offset = -1200f, length = 3000f, margin = 0f, view = 1000f),
        )
        assertEquals(
            ScrollAxis(1250f, 2100f),
            ScrollAxis.of(offset = -1200f, length = 3000f, margin = 50f, view = 1000f),
        )
        // Panned past either end, the value is clamped to the range.
        assertEquals(0f, ScrollAxis.of(offset = 400f, length = 3000f, margin = 0f, view = 1000f).value)
        assertEquals(2000f, ScrollAxis.of(offset = -5000f, length = 3000f, margin = 0f, view = 1000f).value)
    }

    @Test
    fun `a page zoomed wider than the view scrolls left and right`() {
        val state = zoomedIn()
        val h = state.horizontalScroll(layout)
        assertTrue(h.max > 0f)
        assertEquals(page.width * state.scale - 1000f, h.max, 0.01f)
        assertEquals(-state.offset.x, h.value, 0.01f)

        assertTrue(state.accessibilityScrollBy(layout, Offset(200f, 0f)))
        assertEquals(h.value + 200f, state.horizontalScroll(layout).value, 0.01f)
        assertTrue(state.accessibilityScrollBy(layout, Offset(-200f, 0f)))
        assertEquals(h.value, state.horizontalScroll(layout).value, 0.01f)
    }

    @Test
    fun `accessibility scrolling stops at the edges`() {
        val state = zoomedIn()
        state.accessibilityScrollBy(layout, Offset(100_000f, 0f))
        val h = state.horizontalScroll(layout)
        assertEquals(h.max, h.value, 0.01f)
        assertEquals(1000f - page.width * state.scale, state.offset.x, 0.01f, "the page's right edge meets the view's")
        assertFalse(state.accessibilityScrollBy(layout, Offset(1f, 0f)), "nothing further right")

        state.accessibilityScrollBy(layout, Offset(-100_000f, -100_000f))
        assertEquals(0f, state.horizontalScroll(layout).value)
        assertEquals(0f, state.verticalScroll(layout).value)
        assertFalse(state.accessibilityScrollBy(layout, Offset(-1f, -1f)), "nothing further left or up")
    }

    /** A 1000 x 800 pixel view, fitted to the page width: 9.4 px a staff space, the first page's top showing. */
    private fun fitted(): ScoreViewState = ScoreViewState().apply {
        viewSize = IntSize(1000, 800)
        fitWidth(layout)
    }

    @Test
    fun `following leaves a measure on screen where it is`() {
        val state = fitted()
        val before = state.offset
        state.follow(layout, 0, Rect(10f, 10f, 90f, 20f))
        assertEquals(before, state.offset)
    }

    @Test
    fun `following a measure below the view turns to show it at the top, with room above`() {
        val state = fitted()
        val measure = Rect(10f, 100f, 90f, 110f)
        state.follow(layout, 0, measure)
        val shown = state.toScreen(layout, 0, measure)
        assertEquals(ScoreViewState.BRING_INTO_VIEW_MARGIN * state.scale, shown.top, 0.01f)
        assertTrue(shown.bottom < 800f)
        // Back up to an earlier one, such as after a repeat: shown at the top again.
        val earlier = Rect(10f, 10f, 90f, 20f)
        state.follow(layout, 0, earlier)
        assertEquals(ScoreViewState.BRING_INTO_VIEW_MARGIN * state.scale, state.toScreen(layout, 0, earlier).top, 0.01f)
    }

    @Test
    fun `following stops at the end of the score`() {
        val state = fitted()
        val last = Rect(10f, 130f, 90f, 138f)
        state.follow(layout, 1, last)
        val v = state.verticalScroll(layout)
        assertEquals(v.max, v.value, 0.01f)
        assertTrue(state.toScreen(layout, 1, last).bottom <= 800f)
    }

    @Test
    fun `scrolling by a screen reader counts as moving by hand, following doesn't`() {
        val state = fitted()
        state.follow(layout, 0, Rect(10f, 100f, 90f, 110f))
        assertEquals(0, state.handMoves)
        state.accessibilityScrollBy(layout, Offset(0f, 100f))
        assertEquals(1, state.handMoves)
    }
}
