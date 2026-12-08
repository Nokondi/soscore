package org.soscore.layout

import kotlin.math.ceil
import kotlin.math.floor
import org.soscore.layout.LayoutItem.CurveItem
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.LayoutItem.WavyLineItem

/**
 * The outline of what has been drawn, seen from above and from below: for each narrow slice of the page, the
 * highest top and the lowest bottom of anything in it. Used to keep staves, lines of music and marks clear of
 * each other where they actually meet, rather than wherever anything is tall.
 */
internal class Skyline(width: Float) {
    private val slices = ceil(width / SLICE).toInt() + 1
    private val tops = FloatArray(slices) { Float.POSITIVE_INFINITY }
    private val bottoms = FloatArray(slices) { Float.NEGATIVE_INFINITY }

    private fun slice(x: Float): Int = floor(x / SLICE).toInt().coerceIn(0, slices - 1)

    fun add(box: Rect) {
        for (i in slice(box.left)..slice(box.right)) {
            tops[i] = minOf(tops[i], box.top)
            bottoms[i] = maxOf(bottoms[i], box.bottom)
        }
    }

    fun add(item: LayoutItem) = add(item.box())

    fun addAll(items: Iterable<LayoutItem>) = items.forEach(::add)

    /** Adds [other], moved down by [dy]. */
    fun add(other: Skyline, dy: Float) {
        for (i in 0 until minOf(slices, other.slices)) {
            tops[i] = minOf(tops[i], other.tops[i] + dy)
            bottoms[i] = maxOf(bottoms[i], other.bottoms[i] + dy)
        }
    }

    /** The highest top from [left] to [right], or null if nothing is drawn there. */
    fun top(left: Float, right: Float): Float? = (slice(left)..slice(right)).minOf { tops[it] }.takeIf { it.isFinite() }

    /** The lowest bottom from [left] to [right], or null if nothing is drawn there. */
    fun bottom(left: Float, right: Float): Float? =
        (slice(left)..slice(right)).maxOf { bottoms[it] }.takeIf { it.isFinite() }

    /** The highest top of anything, or null if nothing is drawn. */
    val highest: Float? get() = tops.min().takeIf { it.isFinite() }

    /** The lowest bottom of anything, or null if nothing is drawn. */
    val lowest: Float? get() = bottoms.max().takeIf { it.isFinite() }

    /**
     * How far [below] must be moved down, from where it was drawn, to sit [clearance] under this everywhere they
     * share a slice. Null if they share none.
     */
    fun distanceTo(below: Skyline, clearance: Float): Float? {
        var most = Float.NEGATIVE_INFINITY
        for (i in 0 until minOf(slices, below.slices)) {
            if (bottoms[i].isFinite() && below.tops[i].isFinite()) most = maxOf(most, bottoms[i] - below.tops[i])
        }
        return if (most.isFinite()) most + clearance else null
    }

    private companion object {
        /** Width of a slice, in staff spaces. */
        const val SLICE = 0.5f
    }
}

/** Roughly where [this] item is drawn. Text is measured with [TextMetrics]' estimate. */
internal fun LayoutItem.box(): Rect = when (this) {
    is GlyphItem -> bounds

    is LineItem -> Rect(
        minOf(x1, x2),
        minOf(y1, y2) - thickness / 2,
        maxOf(x1, x2),
        maxOf(y1, y2) + thickness / 2,
    )

    is CurveItem -> Rect(x1, minOf(y1, y2) + minOf(0f, height), x2, maxOf(y1, y2) + maxOf(0f, height))

    is WavyLineItem -> Rect(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
        .inflate(amplitude + thickness / 2)

    is TextItem -> TextMetrics.bounds(
        text,
        x,
        y,
        size,
        align,
        bold = style == TextStyle.BOLD,
    ).inflate(-Engraving.HIT_SLOP)
}

internal fun Rect.movedDown(dy: Float): Rect = Rect(left, top + dy, right, bottom + dy)

internal fun LayoutItem.movedDown(dy: Float): LayoutItem = when (this) {
    is GlyphItem -> copy(y = y + dy)
    is LineItem -> copy(y1 = y1 + dy, y2 = y2 + dy)
    is CurveItem -> copy(y1 = y1 + dy, y2 = y2 + dy)
    is WavyLineItem -> copy(y1 = y1 + dy, y2 = y2 + dy)
    is TextItem -> copy(y = y + dy)
}

internal fun HitTarget.movedDown(dy: Float): HitTarget = copy(bounds = bounds.movedDown(dy))
