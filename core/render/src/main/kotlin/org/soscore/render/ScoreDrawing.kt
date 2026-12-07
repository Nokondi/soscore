package org.soscore.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import java.util.IdentityHashMap
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import org.soscore.layout.ElementRef
import org.soscore.layout.LayoutItem
import org.soscore.layout.PageLayout
import org.soscore.layout.PagePart
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout
import org.soscore.layout.TextAlign
import org.soscore.layout.TextStyle

private val DEFAULT_INK = Color(0xFF111111)

// Blue 800: 7.4:1 contrast on white, so selected symbols stay as readable as the rest.
private val DEFAULT_SELECTION = Color(0xFF1565C0)
private val DEFAULT_PAGE_SHADOW = Color(0x33000000)

// Deep orange: 5.2:1 contrast on white. Add mode's cursor is outlined where the selection is filled, so the two
// differ in shape as well as color.
private val DEFAULT_CURSOR = Color(0xFFC2410C)

// Green 800: 5.1:1 contrast on white. The measure playing is outlined, thicker than a range and not tinted, so it
// differs from the selection and the cursor in shape as well as color.
private val DEFAULT_PLAYING = Color(0xFF2E7D32)

/** Opacity of the box drawn behind selected symbols, so selection doesn't depend on color alone. */
internal const val SELECTION_BOX_ALPHA = 0.16f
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
    val cursor: Color = DEFAULT_CURSOR,
    val playing: Color = DEFAULT_PLAYING,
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

/** What [drawScore] needs besides the layout and view: the selection, colors, and the paints to draw with. */
internal class ScoreLook(
    val selection: Set<ElementRef>,
    val colors: ScoreColors,
    val paints: ScorePaints,
    val overlays: Overlays = Overlays.NONE,
) {
    val matcher = SelectionMatcher(selection)

    /** The colour of what [owner] draws: the selection's if it's selected, the ink's otherwise. */
    fun colorOf(owner: ElementRef?): Color = if (matcher.isSelected(owner)) colors.selection else colors.ink
}

internal fun DrawScope.drawScore(layout: ScoreLayout, state: ScoreViewState, look: ScoreLook, layers: PartLayers) {
    val s = state.scale
    layout.pages.forEachIndexed { index, page ->
        val origin = Offset(state.offset.x, state.offset.y + pageTop(layout, index) * s)
        val pageSize = Size(page.width * s, page.height * s)
        // Skip pages that are entirely off screen.
        if (origin.y > size.height || origin.y + pageSize.height < 0f) return@forEachIndexed

        drawRect(look.colors.pageShadow, origin + Offset(PAGE_SHADOW_PX, PAGE_SHADOW_PX), pageSize)
        drawRect(look.colors.paper, origin, pageSize)
        val parts = page.parts.map { part ->
            layers.recorded(this, part, page, s, look) { drawItems(part.items, s, look) }
        }
        translate(origin.x, origin.y) {
            // Every box before any symbol, as the boxes go behind the symbols.
            drawOverlays(look.overlays, index, s, look.colors)
            parts.forEach { drawSelectionBoxes(it.boxes, s, look.colors) }
            parts.forEach { drawLayer(it.layer) }
        }
    }
    layers.finishFrame()
}

/**
 * The drawing of each part of the pages on screen (the title, each line of music, the copyright), recorded once
 * and replayed in later frames. Scrolling then records nothing again, and selecting or editing records only the
 * lines it changes. A part's drawing is recorded again when which of its symbols are selected changes, and when the
 * zoom or colors change. The layout keeps a part that hasn't changed as the same object, so a new one is new.
 */
internal class PartLayers(private val graphics: GraphicsContext) {
    /** A part's recorded drawing, and the boxes behind its selected symbols, in staff spaces from the page's corner. */
    class Recorded(val layer: GraphicsLayer) {
        var boxes: List<Rect> = emptyList()
        internal var scale = 0f
        internal var colors: ScoreColors? = null
        internal var look: ScoreLook? = null
        internal var selected: Set<ElementRef> = emptySet()
    }

    private var current = IdentityHashMap<PagePart, Recorded>()
    private var previous = IdentityHashMap<PagePart, Recorded>()

    /** [part] of [page], recorded with [draw] unless what it shows is as it was. */
    fun recorded(
        scope: DrawScope,
        part: PagePart,
        page: PageLayout,
        scale: Float,
        look: ScoreLook,
        draw: DrawScope.() -> Unit,
    ): Recorded {
        val known = current[part] ?: previous.remove(part)
        val r = known ?: Recorded(graphics.createGraphicsLayer())
        current[part] = r
        var changed = known == null || r.scale != scale || r.colors != look.colors
        if (r.look !== look) {
            val selected = selectedIn(part, look.matcher)
            changed = changed || selected != r.selected
            r.selected = selected
            r.boxes = part.hitTargets.filter { look.matcher.isSelected(it.ref) }.map { it.bounds }
            r.look = look
        }
        if (changed) {
            // Recorded in page coordinates, so every part of a page lines up with the page's corner.
            val size = IntSize(ceil(page.width * scale).toInt(), ceil(page.height * scale).toInt())
            with(scope) { r.layer.record(size, draw) }
            r.scale = scale
            r.colors = look.colors
        }
        return r
    }

    /** Lets go of the drawings of parts not drawn since the last call: they've gone off screen, or changed. */
    fun finishFrame() {
        previous.values.forEach { graphics.releaseGraphicsLayer(it.layer) }
        previous = current
        current = IdentityHashMap()
    }

    fun release() {
        (previous.values + current.values).forEach { graphics.releaseGraphicsLayer(it.layer) }
        previous.clear()
        current.clear()
    }
}

/** The owners of [part]'s drawn symbols, and its tappable symbols, that [matcher] says are selected. */
private fun selectedIn(part: PagePart, matcher: SelectionMatcher): Set<ElementRef> {
    val selected = HashSet<ElementRef>()
    part.items.forEach { item -> item.owner?.let { if (matcher.isSelected(it)) selected += it } }
    part.hitTargets.forEach { if (matcher.isSelected(it.ref)) selected += it.ref }
    return selected
}

/** One page on its own, filling the draw area at [scale] pixels per staff space, as the screenshot tests render it. */
internal fun DrawScope.drawPageAlone(page: PageLayout, scale: Float, colors: ScoreColors, paints: ScorePaints) {
    drawRect(colors.paper)
    drawItems(page.items, scale, ScoreLook(emptySet(), colors, paints))
}

/**
 * A tinted box behind each selected symbol, given by its [bounds] on the page: a second cue besides color, visible
 * to color-blind users.
 */
private fun DrawScope.drawSelectionBoxes(bounds: List<Rect>, s: Float, colors: ScoreColors) {
    for (b in bounds) {
        drawRoundRect(
            color = colors.selection.copy(alpha = SELECTION_BOX_ALPHA),
            topLeft = Offset(b.left * s, b.top * s),
            size = Size(b.width * s, b.height * s),
            cornerRadius = CornerRadius(SELECTION_BOX_CORNER * s),
        )
    }
}

/** [items] at [s] pixels per staff space, from the top-left corner of their page. */
private fun DrawScope.drawItems(items: List<LayoutItem>, s: Float, look: ScoreLook) {
    val colors = look.colors
    val paints = look.paints
    val matcher = look.matcher
    val ink = colors.ink.toArgb()
    val selected = colors.selection.toArgb()
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        for (item in items) {
            when (item) {
                is LayoutItem.LineItem -> drawLine(
                    color = look.colorOf(item.owner),
                    start = Offset(item.x1 * s, item.y1 * s),
                    end = Offset(item.x2 * s, item.y2 * s),
                    strokeWidth = maxOf(item.thickness * s, 1f),
                    cap = StrokeCap.Butt,
                )

                is LayoutItem.GlyphItem -> {
                    paints.glyph.textSize = STAFF_SPACES_PER_EM * s * item.scale
                    paints.glyph.color = if (matcher.isSelected(item.owner)) selected else ink
                    native.drawText(item.glyph.text, item.x * s, item.y * s, paints.glyph)
                }

                is LayoutItem.CurveItem -> drawPath(tiePath(item, s), color = look.colorOf(item.owner))

                is LayoutItem.WavyLineItem -> drawPath(
                    wavyPath(item, s),
                    color = look.colorOf(item.owner),
                    style = Stroke(width = maxOf(item.thickness * s, 1f), cap = StrokeCap.Round),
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
                    native.drawText(item.text, item.x * s, item.y * s, paints.text)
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
private fun tiePath(tie: LayoutItem.CurveItem, s: Float): Path {
    val x1 = tie.x1 * s
    val x2 = tie.x2 * s
    val y1 = tie.y1 * s
    val y2 = tie.y2 * s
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

/**
 * A wavy line as a path to stroke: half-waves along the line between its ends, each a quadratic curve whose control
 * point sits twice the wave's amplitude to one side, alternately, so the curve reaches the amplitude at its middle.
 * The waves are stretched a little so a whole number of half-waves fits.
 */
private fun wavyPath(wave: LayoutItem.WavyLineItem, s: Float): Path {
    val dx = (wave.x2 - wave.x1) * s
    val dy = (wave.y2 - wave.y1) * s
    val length = hypot(dx, dy)
    val halves = maxOf(1, (length / (wave.wavelength * s / 2)).roundToInt())
    // Along the line, one half-wave at a time, and across it, the way the first half-wave bows.
    val stepX = dx / halves
    val stepY = dy / halves
    val acrossX = if (length > 0f) -dy / length * wave.amplitude * s * 2 else 0f
    val acrossY = if (length > 0f) dx / length * wave.amplitude * s * 2 else 0f
    return Path().apply {
        var x = wave.x1 * s
        var y = wave.y1 * s
        moveTo(x, y)
        for (i in 0 until halves) {
            val side = if (i % 2 == 0) 1f else -1f
            quadraticTo(x + stepX / 2 + side * acrossX, y + stepY / 2 + side * acrossY, x + stepX, y + stepY)
            x += stepX
            y += stepY
        }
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
