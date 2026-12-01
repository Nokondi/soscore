package org.soscore.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.layout.PageLayout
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
}
