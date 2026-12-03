package org.soscore.render

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import org.soscore.layout.ElementRef
import org.soscore.layout.HitTarget
import org.soscore.layout.RangeRect
import org.soscore.layout.ScoreLayout

// Red 700: 6.5:1 contrast on white. Warnings are dashed outlines, so they differ from the range's solid one in shape.
private val DEFAULT_WARNING = Color(0xFFB3261E)

/** The color of the outlines around measures that are too short or too long. */
val ScoreColors.warning: Color get() = DEFAULT_WARNING

/**
 * What's drawn over the pages besides the symbols: the selected range, as a tinted box with a solid outline around
 * its measures on each line, and [flagged] measures, too short or too long, each staff of one outlined with dashes.
 */
internal class Overlays(val range: List<RangeRect>, val flagged: List<RangeRect>) {
    companion object {
        val NONE = Overlays(emptyList(), emptyList())

        fun of(layout: ScoreLayout, selection: Set<ElementRef>, flagged: List<ElementRef.RangeRef>): Overlays {
            val range = (selection.firstOrNull() as? ElementRef.RangeRef)?.let(layout::rangeRects).orEmpty()
            return Overlays(range, flagged.flatMap(layout::rangeRects))
        }
    }
}

/** Page [page]'s overlays, at [s] pixels per staff space, from the page's top-left corner. */
internal fun DrawScope.drawOverlays(overlays: Overlays, page: Int, s: Float, colors: ScoreColors) {
    for (r in overlays.range) {
        if (r.page != page) continue
        val topLeft = Offset((r.bounds.left - PAD) * s, (r.bounds.top - PAD) * s)
        val size = Size((r.bounds.width + 2 * PAD) * s, (r.bounds.height + 2 * PAD) * s)
        drawRoundRect(colors.selection.copy(alpha = RANGE_ALPHA), topLeft, size, CornerRadius(CORNER * s))
        drawRoundRect(colors.selection, topLeft, size, CornerRadius(CORNER * s), style = Stroke(OUTLINE * s))
    }
    val dashes = PathEffect.dashPathEffect(floatArrayOf(DASH * s, DASH * s))
    for (r in overlays.flagged) {
        if (r.page != page) continue
        drawRoundRect(
            colors.warning,
            Offset((r.bounds.left - PAD) * s, (r.bounds.top - PAD) * s),
            Size((r.bounds.width + 2 * PAD) * s, (r.bounds.height + 2 * PAD) * s),
            CornerRadius(CORNER * s),
            style = Stroke(OUTLINE * s, pathEffect = dashes),
        )
    }
}

/** Sizes in staff spaces: room around the staves, corners, outlines and dashes. */
private const val PAD = 0.6f
private const val CORNER = 0.4f
private const val OUTLINE = 0.18f
private const val DASH = 0.5f
internal const val RANGE_ALPHA = 0.12f

/**
 * The selected range's node, over its focus measure, so screen-reader and switch users can hear what it holds, open
 * its menu with a long click, and change everything in it with its actions. It's read first, as the cursor is.
 */
@Composable
internal fun RangeNode(layout: ScoreLayout, state: ScoreViewState, range: ElementRef.RangeRef, text: SymbolText) {
    val (page, bounds) = layout.rangeRects(range).firstOrNull { it.focus }?.let { it.page to it.bounds } ?: return
    val tap = ScoreTap(page, bounds.left, bounds.top, HitTarget(range, bounds))
    SymbolNode(
        bounds = { state.toScreen(layout, page, bounds) },
        description = { "Range, ${text.describe(range)}" },
        actions = { text.actions(range) },
        selected = true,
        order = -1,
        heading = false,
        onClick = {},
        onLongClick = { text.menu(tap) },
    )
}
