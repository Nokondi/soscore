package org.soscore.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import org.soscore.layout.ElementRef
import org.soscore.layout.HitTarget
import org.soscore.layout.LayoutItem
import org.soscore.layout.PageLayout
import org.soscore.layout.ScoreLayout
import org.soscore.layout.TextAlign

private val DEFAULT_INK = Color(0xFF111111)
private val DEFAULT_SELECTION = Color(0xFF1565C0)
private val DEFAULT_PAGE_SHADOW = Color(0x33000000)

/** Offset of the page drop shadow, in pixels. */
private const val PAGE_SHADOW_PX = 3f

/** Tap tolerance: about a fingertip's width in pixels, but never less than half a staff space. */
private const val TAP_SLOP_PX = 24f
private const val MIN_TAP_SLOP = 0.5f

/** SMuFL fonts are designed so that one em is four staff spaces. */
private const val STAFF_SPACES_PER_EM = 4f

/** Result of a tap on the score: which page, where on it (in staff spaces), and what was hit. */
data class ScoreTap(val pageIndex: Int, val x: Float, val y: Float, val hit: HitTarget?)

/** Zoom and scroll position of a [ScoreView]. Survives recomposition; hoist it to keep it across layouts. */
@Stable
class ScoreViewState {
    /** Pixels per staff space. 0 until the view has been measured and fitted. */
    var scale by mutableFloatStateOf(0f)
        internal set

    /** Screen position of the top-left corner of the first page. */
    var offset by mutableStateOf(Offset.Zero)
        internal set

    internal var viewSize = IntSize.Zero

    fun fitWidth(layout: ScoreLayout) {
        val pageWidth = layout.pages.firstOrNull()?.width ?: return
        if (viewSize.width == 0) return
        scale = (viewSize.width * FIT_WIDTH_FRACTION / pageWidth).coerceIn(MIN_SCALE, MAX_SCALE)
        offset = Offset((viewSize.width - pageWidth * scale) / 2f, PAGE_GAP * scale)
    }

    internal fun zoomBy(factor: Float, focus: Offset) {
        val newScale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val f = newScale / scale
        offset = focus + (offset - focus) * f
        scale = newScale
    }

    companion object {
        /** Fraction of the view width a page fills after "fit width". */
        const val FIT_WIDTH_FRACTION = 0.94f
        const val MIN_SCALE = 2f
        const val MAX_SCALE = 80f

        /** Space between pages, in staff spaces. */
        const val PAGE_GAP = 4f
    }
}

@Composable
fun rememberScoreViewState(): ScoreViewState = remember { ScoreViewState() }

/** Colors used to draw the score. The paper stays white in dark mode, like printed music. */
data class ScoreColors(
    val ink: Color = DEFAULT_INK,
    val paper: Color = Color.White,
    val selection: Color = DEFAULT_SELECTION,
    val pageShadow: Color = DEFAULT_PAGE_SHADOW,
)

/**
 * Draws a [ScoreLayout] as a vertical stack of pages. Pinch to zoom, drag to scroll,
 * double-tap to fit the page width. Taps are reported through [onTap].
 */
@Composable
fun ScoreView(
    layout: ScoreLayout,
    modifier: Modifier = Modifier,
    state: ScoreViewState = rememberScoreViewState(),
    selection: Set<ElementRef> = emptySet(),
    colors: ScoreColors = ScoreColors(),
    onTap: (ScoreTap) -> Unit = {},
) {
    val context = LocalContext.current
    val paints = remember(context) { ScorePaints(ResourcesCompat.getFont(context, R.font.bravura)!!) }
    val currentLayout by rememberUpdatedState(layout)
    val currentOnTap by rememberUpdatedState(onTap)

    Canvas(
        modifier
            .onSizeChanged { size ->
                val first = state.viewSize == IntSize.Zero
                state.viewSize = size
                if (first || state.scale == 0f) state.fitWidth(currentLayout)
            }
            .pointerInput(state) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    if (state.scale == 0f) return@detectTransformGestures
                    state.offset += pan
                    if (zoom != 1f) state.zoomBy(zoom, centroid)
                }
            }
            .pointerInput(state) {
                detectTapGestures(
                    onDoubleTap = { state.fitWidth(currentLayout) },
                    onTap = { pos -> hitTest(currentLayout, state, pos)?.let(currentOnTap) },
                )
            },
    ) {
        if (state.scale == 0f) return@Canvas
        drawScore(layout, state, selection, colors, paints)
    }
}

/** Top of page [index] in staff spaces, measured from the top of the first page. */
private fun pageTop(layout: ScoreLayout, index: Int): Float {
    var y = 0f
    for (i in 0 until index) y += layout.pages[i].height + ScoreViewState.PAGE_GAP
    return y
}

private fun hitTest(layout: ScoreLayout, state: ScoreViewState, pos: Offset): ScoreTap? {
    val x = (pos.x - state.offset.x) / state.scale
    val yAll = (pos.y - state.offset.y) / state.scale
    layout.pages.forEachIndexed { i, page ->
        val top = pageTop(layout, i)
        val y = yAll - top
        if (x in 0f..page.width && y in 0f..page.height) {
            val slop = maxOf(MIN_TAP_SLOP, TAP_SLOP_PX / state.scale)
            return ScoreTap(i, x, y, page.hitTest(x, y, slop))
        }
    }
    return null
}

private class ScorePaints(bravura: Typeface) {
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = bravura
        isSubpixelText = true
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.SERIF
        isSubpixelText = true
    }
}

private fun DrawScope.drawScore(
    layout: ScoreLayout,
    state: ScoreViewState,
    selection: Set<ElementRef>,
    colors: ScoreColors,
    paints: ScorePaints,
) {
    val s = state.scale
    val selectedEvents = selection.mapNotNull {
        when (it) {
            is ElementRef.NoteRef -> it.eventId
            is ElementRef.EventRef -> it.eventId
            else -> null
        }
    }.toSet()

    fun isSelected(owner: ElementRef?): Boolean = when (owner) {
        null -> false

        in selection -> true

        // Selecting a whole event highlights all of its notes.
        is ElementRef.NoteRef -> ElementRef.EventRef(owner.eventId) in selection

        // The stem is highlighted along with any selected note of its chord.
        is ElementRef.EventRef -> owner.eventId in selectedEvents

        else -> false
    }

    layout.pages.forEachIndexed { index, page ->
        val origin = Offset(state.offset.x, state.offset.y + pageTop(layout, index) * s)
        val pageSize = Size(page.width * s, page.height * s)
        // Skip pages that are entirely off screen.
        if (origin.y > size.height || origin.y + pageSize.height < 0f) return@forEachIndexed

        drawRect(colors.pageShadow, origin + Offset(PAGE_SHADOW_PX, PAGE_SHADOW_PX), pageSize)
        drawRect(colors.paper, origin, pageSize)
        drawPage(page, origin, s, colors, paints, ::isSelected)
    }
}

private fun DrawScope.drawPage(
    page: PageLayout,
    origin: Offset,
    s: Float,
    colors: ScoreColors,
    paints: ScorePaints,
    isSelected: (ElementRef?) -> Boolean,
) {
    val ink = colors.ink.toArgb()
    val selected = colors.selection.toArgb()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        for (item in page.items) {
            when (item) {
                is LayoutItem.LineItem -> drawLine(
                    color = if (isSelected(item.owner)) colors.selection else colors.ink,
                    start = Offset(origin.x + item.x1 * s, origin.y + item.y1 * s),
                    end = Offset(origin.x + item.x2 * s, origin.y + item.y2 * s),
                    strokeWidth = maxOf(item.thickness * s, 1f),
                    cap = StrokeCap.Butt,
                )

                is LayoutItem.GlyphItem -> {
                    paints.glyph.textSize = STAFF_SPACES_PER_EM * s
                    paints.glyph.color = if (isSelected(item.owner)) selected else ink
                    native.drawText(item.glyph.text, origin.x + item.x * s, origin.y + item.y * s, paints.glyph)
                }

                is LayoutItem.TextItem -> {
                    paints.text.textSize = item.size * s
                    paints.text.color = ink
                    paints.text.textAlign = when (item.align) {
                        TextAlign.LEFT -> Paint.Align.LEFT
                        TextAlign.CENTER -> Paint.Align.CENTER
                        TextAlign.RIGHT -> Paint.Align.RIGHT
                    }
                    native.drawText(item.text, origin.x + item.x * s, origin.y + item.y * s, paints.text)
                }
            }
        }
    }
}
