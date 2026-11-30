package org.soscore.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout

/** Zoom and scroll position of a [ScoreView]. Survives recomposition; hoist it to keep it across layouts. */
@Stable
class ScoreViewState {
    /** Pixels per staff space. 0 until the view has been measured and fitted. */
    var scale by mutableFloatStateOf(0f)
        internal set

    /** Screen position of the top-left corner of the first page. */
    var offset by mutableStateOf(Offset.Zero)
        internal set

    internal var viewSize by mutableStateOf(IntSize.Zero)

    fun fitWidth(layout: ScoreLayout) {
        val pageWidth = layout.pages.firstOrNull()?.width ?: return
        if (viewSize.width == 0) return
        scale = (viewSize.width * FIT_WIDTH_FRACTION / pageWidth).coerceIn(MIN_SCALE, MAX_SCALE)
        offset = Offset((viewSize.width - pageWidth * scale) / 2f, PAGE_GAP * scale)
    }

    /** Screen position of the selected symbol while it is on screen; set by [ScoreView]. */
    internal var selectionCenter: () -> Offset? = { null }

    /** Zooms in one step around the selected symbol if it's on screen, otherwise around the view's centre. */
    fun zoomIn() = zoomBy(ZOOM_STEP, zoomFocus)

    /** Zooms out one step around the selected symbol if it's on screen, otherwise around the view's centre. */
    fun zoomOut() = zoomBy(1f / ZOOM_STEP, zoomFocus)

    private val zoomFocus: Offset get() = selectionCenter() ?: viewCenter

    internal fun zoomBy(factor: Float, focus: Offset) {
        if (scale == 0f) return
        val newScale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        offset = focus + (offset - focus) * (newScale / scale)
        scale = newScale
    }

    internal fun scrollBy(delta: Offset) {
        offset -= delta
    }

    private val viewCenter: Offset get() = Offset(viewSize.width / 2f, viewSize.height / 2f)

    /** Screen rectangle, in pixels, of [rect] on page [pageIndex]. */
    internal fun toScreen(layout: ScoreLayout, pageIndex: Int, rect: Rect): Rect {
        val top = pageTop(layout, pageIndex)
        return Rect(
            offset.x + rect.left * scale,
            offset.y + (top + rect.top) * scale,
            offset.x + rect.right * scale,
            offset.y + (top + rect.bottom) * scale,
        )
    }

    /** Scrolls the least amount needed to show [rect] on page [pageIndex], with a little room around it. */
    internal fun bringIntoView(layout: ScoreLayout, pageIndex: Int, rect: Rect) {
        if (scale == 0f || viewSize == IntSize.Zero) return
        val r = toScreen(layout, pageIndex, rect.inflate(BRING_INTO_VIEW_MARGIN))
        val dx = when {
            r.left < 0f -> r.left
            r.right > viewSize.width -> minOf(r.right - viewSize.width, r.left)
            else -> 0f
        }
        val dy = when {
            r.top < 0f -> r.top
            r.bottom > viewSize.height -> minOf(r.bottom - viewSize.height, r.top)
            else -> 0f
        }
        if (dx != 0f || dy != 0f) scrollBy(Offset(dx, dy))
    }

    companion object {
        /** Fraction of the view width a page fills after "fit width". */
        const val FIT_WIDTH_FRACTION = 0.94f
        const val MIN_SCALE = 2f
        const val MAX_SCALE = 80f

        /** Zoom factor for one press of a zoom button or key. */
        const val ZOOM_STEP = 1.25f

        /** Space between pages, in staff spaces. */
        const val PAGE_GAP = 4f

        /** Room kept around a symbol scrolled into view, in staff spaces. */
        const val BRING_INTO_VIEW_MARGIN = 3f
    }
}

@Composable
fun rememberScoreViewState(): ScoreViewState = remember { ScoreViewState() }

/** Top of page [index] in staff spaces, measured from the top of the first page. */
internal fun pageTop(layout: ScoreLayout, index: Int): Float {
    var y = 0f
    for (i in 0 until index) y += layout.pages[i].height + ScoreViewState.PAGE_GAP
    return y
}

/** Height of all pages stacked, in staff spaces. */
internal fun contentHeight(layout: ScoreLayout): Float =
    if (layout.pages.isEmpty()) 0f else pageTop(layout, layout.pages.lastIndex) + layout.pages.last().height
