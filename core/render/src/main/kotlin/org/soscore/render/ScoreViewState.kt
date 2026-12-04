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
import kotlin.math.abs
import org.soscore.layout.ElementRef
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

    /**
     * How many times the view has been scrolled or zoomed by hand (touch, a screen reader or switch, a double tap to
     * fit), or its selection moved: while the score plays, any of these stops the view following the music.
     */
    internal var handMoves = 0

    /**
     * The largest size, in pixels a staff space, the continuous view is fitted to, or null for the page view: set by
     * the app, so that [fit], double-tap and `Ctrl+0` fit what's shown.
     */
    var lineScale: Float? by mutableStateOf(null)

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

    /** Horizontal scroll position for accessibility services: the pages' full width, edge to edge. */
    internal fun horizontalScroll(layout: ScoreLayout): ScrollAxis =
        ScrollAxis.of(offset.x, contentWidth(layout) * scale, margin = 0f, viewSize.width.toFloat())

    /** Vertical scroll position for accessibility services: all pages, with the page gap above and below. */
    internal fun verticalScroll(layout: ScoreLayout): ScrollAxis =
        ScrollAxis.of(offset.y, contentHeight(layout) * scale, margin = PAGE_GAP * scale, viewSize.height.toFloat())

    /**
     * Scrolls by [delta] pixels as an accessibility scroll action asks (TalkBack, Switch Access), stopping at the
     * ends of the score. Returns whether the view moved.
     */
    internal fun accessibilityScrollBy(layout: ScoreLayout, delta: Offset): Boolean {
        if (scale == 0f) return false
        val dx = horizontalScroll(layout).clampedDelta(delta.x)
        val dy = verticalScroll(layout).clampedDelta(delta.y)
        if (dx == 0f && dy == 0f) return false
        handMoves++
        scrollBy(Offset(dx, dy))
        return true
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

    /**
     * The page under screen point [pos], and where on it, in staff spaces from its corner: the nearest page, if [pos]
     * is between pages. Null before the view has a size.
     */
    internal fun toPage(layout: ScoreLayout, pos: Offset): Triple<Int, Float, Float>? {
        if (scale == 0f || layout.pages.isEmpty()) return null
        val x = (pos.x - offset.x) / scale
        val y = (pos.y - offset.y) / scale
        val page = layout.pages.indices.lastOrNull { pageTop(layout, it) - PAGE_GAP / 2 <= y } ?: 0
        return Triple(page, x, y - pageTop(layout, page))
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

/** Where [ref] is drawn on the view, in pixels, or null if it isn't drawn: for showing a menu by it. */
fun ScoreViewState.screenBounds(layout: ScoreLayout, ref: ElementRef): Rect? =
    layout.locate(ref)?.let { (page, bounds) -> toScreen(layout, page, bounds) }

/**
 * Follows the music: if [rect] on page [pageIndex], the measure playing, isn't all on screen, scrolls to show it near
 * the top left, so the lines after it come into view below it, as a page is turned, rather than a line at a time.
 * Stays within the score's ends.
 */
internal fun ScoreViewState.follow(layout: ScoreLayout, pageIndex: Int, rect: Rect) {
    if (scale == 0f || viewSize == IntSize.Zero) return
    val r = toScreen(layout, pageIndex, rect.inflate(ScoreViewState.BRING_INTO_VIEW_MARGIN))
    val dx = if (r.left < 0f || r.right > viewSize.width) r.left else 0f
    val dy = if (r.top < 0f || r.bottom > viewSize.height) r.top else 0f
    val delta = Offset(horizontalScroll(layout).clampedDelta(dx), verticalScroll(layout).clampedDelta(dy))
    if (delta != Offset.Zero) scrollBy(delta)
}

/** Fits what's shown to the view: a page's width, or, in the continuous view, the line's height. */
fun ScoreViewState.fit(layout: ScoreLayout) {
    val line = lineScale
    if (line == null) fitWidth(layout) else fitHeight(layout, line)
}

/**
 * Fits the first page's height to the view, at no more than [maxScale] pixels a staff space, and shows its left
 * end: for the continuous view, whose one page is a single long line of music scrolled sideways.
 */
fun ScoreViewState.fitHeight(layout: ScoreLayout, maxScale: Float) {
    val page = layout.pages.firstOrNull() ?: return
    if (viewSize.height == 0) return
    scale =
        minOf(
            viewSize.height * ScoreViewState.FIT_WIDTH_FRACTION / page.height,
            maxScale,
        ).coerceIn(ScoreViewState.MIN_SCALE, ScoreViewState.MAX_SCALE)
    offset = Offset(0f, maxOf(0f, (viewSize.height - page.height * scale) / 2f))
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

/** Width of the widest page, in staff spaces. Pages are lined up on their left edges. */
internal fun contentWidth(layout: ScoreLayout): Float = layout.pages.maxOfOrNull { it.width } ?: 0f

/**
 * One scroll axis as accessibility services see it, in pixels: [value] is how far the view has scrolled from the
 * start of the content and [max] how far it can go. When the content fits in the view, both are 0, so no scroll
 * actions are offered in that direction.
 */
internal data class ScrollAxis(val value: Float, val max: Float) {
    /** The part of a scroll of [delta] pixels that stays within the content; 0 if under half a pixel. */
    fun clampedDelta(delta: Float): Float =
        ((value + delta).coerceIn(0f, max) - value).takeIf { abs(it) >= HALF_PIXEL } ?: 0f

    companion object {
        private const val HALF_PIXEL = 0.5f

        /**
         * The axis for content [length] pixels long that starts at screen position [offset], with [margin] pixels
         * of space allowed before and after it, in a view [view] pixels long.
         */
        fun of(offset: Float, length: Float, margin: Float, view: Float): ScrollAxis {
            val max = maxOf(0f, length + 2 * margin - view).takeIf { it >= HALF_PIXEL } ?: 0f
            // Within half a pixel of an end counts as at it, so rounding doesn't leave a scroll action that does
            // nothing visible.
            val value = when (val v = (margin - offset).coerceIn(0f, max)) {
                in 0f..HALF_PIXEL -> 0f
                in max - HALF_PIXEL..max -> max
                else -> v
            }
            return ScrollAxis(value, max)
        }
    }
}
