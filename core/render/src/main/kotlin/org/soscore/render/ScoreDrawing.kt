package org.soscore.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.soscore.layout.ElementRef
import org.soscore.layout.LayoutItem
import org.soscore.layout.PageLayout
import org.soscore.layout.ScoreLayout
import org.soscore.layout.TextAlign
import org.soscore.layout.TextStyle

private val DEFAULT_INK = Color(0xFF111111)

// Blue 800: 7.4:1 contrast on white, so selected symbols stay as readable as the rest.
private val DEFAULT_SELECTION = Color(0xFF1565C0)
private val DEFAULT_PAGE_SHADOW = Color(0x33000000)

/** Opacity of the box drawn behind selected symbols, so selection doesn't depend on color alone. */
private const val SELECTION_BOX_ALPHA = 0.16f
private const val SELECTION_BOX_CORNER = 0.3f

/** Offset of the page drop shadow, in pixels. */
private const val PAGE_SHADOW_PX = 3f

/** Width of the keyboard focus ring around the score, in pixels. */
private const val FOCUS_RING_PX = 6f

/** SMuFL fonts are designed so that one em is four staff spaces. */
private const val STAFF_SPACES_PER_EM = 4f

/** Colors used to draw the score. The paper stays white in dark mode, like printed music. */
data class ScoreColors(
    val ink: Color = DEFAULT_INK,
    val paper: Color = Color.White,
    val selection: Color = DEFAULT_SELECTION,
    val pageShadow: Color = DEFAULT_PAGE_SHADOW,
    val focusRing: Color = DEFAULT_SELECTION,
)

internal class ScorePaints(bravura: Typeface) {
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = bravura
        isSubpixelText = true
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.SERIF
        isSubpixelText = true
    }

    /** The serif typeface in each style text is drawn in. */
    val typefaces: Map<TextStyle, Typeface> = mapOf(
        TextStyle.PLAIN to Typeface.SERIF,
        TextStyle.ITALIC to Typeface.create(Typeface.SERIF, Typeface.ITALIC),
        TextStyle.BOLD to Typeface.create(Typeface.SERIF, Typeface.BOLD),
    )
}

/** Whether a drawn item belongs to the selection. */
internal class SelectionMatcher(private val selection: Set<ElementRef>) {
    private val selectedEvents = selection.mapNotNull {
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
}

internal fun DrawScope.drawScore(
    layout: ScoreLayout,
    state: ScoreViewState,
    selection: Set<ElementRef>,
    colors: ScoreColors,
    paints: ScorePaints,
) {
    val s = state.scale
    val matcher = SelectionMatcher(selection)
    layout.pages.forEachIndexed { index, page ->
        val origin = Offset(state.offset.x, state.offset.y + pageTop(layout, index) * s)
        val pageSize = Size(page.width * s, page.height * s)
        // Skip pages that are entirely off screen.
        if (origin.y > size.height || origin.y + pageSize.height < 0f) return@forEachIndexed

        drawRect(colors.pageShadow, origin + Offset(PAGE_SHADOW_PX, PAGE_SHADOW_PX), pageSize)
        drawRect(colors.paper, origin, pageSize)
        drawSelectionBoxes(page, origin, s, colors, matcher)
        drawPage(page, origin, s, colors, paints, matcher)
    }
}

/** One page on its own, filling the draw area at [scale] pixels per staff space, as the screenshot tests render it. */
internal fun DrawScope.drawPageAlone(page: PageLayout, scale: Float, colors: ScoreColors, paints: ScorePaints) {
    drawRect(colors.paper)
    drawPage(page, Offset.Zero, scale, colors, paints, SelectionMatcher(emptySet()))
}

/** A tinted box behind each selected symbol: a second cue besides color, visible to color-blind users. */
private fun DrawScope.drawSelectionBoxes(
    page: PageLayout,
    origin: Offset,
    s: Float,
    colors: ScoreColors,
    matcher: SelectionMatcher,
) {
    for (target in page.hitTargets) {
        if (!matcher.isSelected(target.ref)) continue
        val b = target.bounds
        drawRoundRect(
            color = colors.selection.copy(alpha = SELECTION_BOX_ALPHA),
            topLeft = Offset(origin.x + b.left * s, origin.y + b.top * s),
            size = Size(b.width * s, b.height * s),
            cornerRadius = CornerRadius(SELECTION_BOX_CORNER * s),
        )
    }
}

private fun DrawScope.drawPage(
    page: PageLayout,
    origin: Offset,
    s: Float,
    colors: ScoreColors,
    paints: ScorePaints,
    matcher: SelectionMatcher,
) {
    val ink = colors.ink.toArgb()
    val selected = colors.selection.toArgb()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        for (item in page.items) {
            when (item) {
                is LayoutItem.LineItem -> drawLine(
                    color = if (matcher.isSelected(item.owner)) colors.selection else colors.ink,
                    start = Offset(origin.x + item.x1 * s, origin.y + item.y1 * s),
                    end = Offset(origin.x + item.x2 * s, origin.y + item.y2 * s),
                    strokeWidth = maxOf(item.thickness * s, 1f),
                    cap = StrokeCap.Butt,
                )

                is LayoutItem.GlyphItem -> {
                    paints.glyph.textSize = STAFF_SPACES_PER_EM * s * item.scale
                    paints.glyph.color = if (matcher.isSelected(item.owner)) selected else ink
                    native.drawText(item.glyph.text, origin.x + item.x * s, origin.y + item.y * s, paints.glyph)
                }

                is LayoutItem.CurveItem -> drawPath(
                    tiePath(item, origin, s),
                    color = if (matcher.isSelected(item.owner)) colors.selection else colors.ink,
                )

                is LayoutItem.TextItem -> {
                    paints.text.textSize = item.size * s
                    paints.text.typeface = paints.typefaces.getValue(item.style)
                    paints.text.color = if (matcher.isSelected(item.owner)) selected else ink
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

/**
 * A tie as a filled shape: an outer curve bowing the full height away from the line between its ends, and an inner
 * one bowing less by the tie's thickness, meeting at the ends so it tapers to a point. Control points 4/3 of the
 * bow away from that line make a cubic curve reach the full bow at its middle.
 */
private fun tiePath(tie: LayoutItem.CurveItem, origin: Offset, s: Float): Path {
    val x1 = origin.x + tie.x1 * s
    val x2 = origin.x + tie.x2 * s
    val y1 = origin.y + tie.y1 * s
    val y2 = origin.y + tie.y2 * s
    val third = (x2 - x1) / 3
    // The line between the ends, a third and two thirds along.
    val yA = y1 + (y2 - y1) / 3
    val yB = y2 - (y2 - y1) / 3
    val direction = if (tie.height < 0) -1f else 1f
    val outer = tie.height * s * CUBIC_REACH
    val inner = (tie.height - direction * tie.thickness) * s * CUBIC_REACH
    return Path().apply {
        moveTo(x1, y1)
        cubicTo(x1 + third, yA + outer, x2 - third, yB + outer, x2, y2)
        cubicTo(x2 - third, yB + inner, x1 + third, yA + inner, x1, y1)
        close()
    }
}

/** How far a cubic curve's control points sit from its ends, relative to how far its middle bows. */
private const val CUBIC_REACH = 4f / 3f

/** Ring around the whole view while it has keyboard focus. */
internal fun DrawScope.drawFocusRing(colors: ScoreColors) {
    val inset = FOCUS_RING_PX / 2
    drawRect(
        color = colors.focusRing,
        topLeft = Offset(inset, inset),
        size = Size(size.width - FOCUS_RING_PX, size.height - FOCUS_RING_PX),
        style = Stroke(FOCUS_RING_PX),
    )
}
