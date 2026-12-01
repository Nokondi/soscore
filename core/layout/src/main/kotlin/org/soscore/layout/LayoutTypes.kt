package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.ElementId

/*
 * Layout output. All coordinates are in staff spaces (the distance between two staff lines),
 * relative to the top-left corner of the page, with y pointing down.
 * The renderer multiplies by a pixels-per-staff-space factor to draw.
 */

data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
    fun inflate(by: Float): Rect = Rect(left - by, top - by, right + by, bottom + by)

    /** This rectangle grown evenly about its centre until it is at least [size] wide and [size] tall. */
    fun atLeast(size: Float): Rect {
        val dx = maxOf(0f, (size - width) / 2)
        val dy = maxOf(0f, (size - height) / 2)
        return Rect(left - dx, top - dy, right + dx, bottom + dy)
    }
    fun union(other: Rect): Rect =
        Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    /** Distance from (x, y) to the nearest edge, or 0 if inside. */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = maxOf(left - x, 0f, x - right)
        val dy = maxOf(top - y, 0f, y - bottom)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}

/** What a drawn item belongs to, used for selection and hit-testing. */
sealed interface ElementRef {
    /** A whole note, chord, or rest. */
    data class EventRef(val eventId: ElementId) : ElementRef

    /** One note within a chord (or the only note of a single note). */
    data class NoteRef(val eventId: ElementId, val noteIndex: Int) : ElementRef

    /** A clef, key signature or time signature set on a measure. */
    data class AttributeRef(val measureId: ElementId, val kind: AttributeKind) : ElementRef
}

enum class AttributeKind { CLEF, KEY, TIME }

/** Something to draw. */
sealed interface LayoutItem {
    val owner: ElementRef?

    /** A SMuFL glyph whose origin (baseline, left edge) is at ([x], [y]). */
    data class GlyphItem(val glyph: Glyph, val x: Float, val y: Float, override val owner: ElementRef? = null) :
        LayoutItem {
        val bounds: Rect
            get() {
                val m = Bravura.metrics(glyph)
                return Rect(x + m.bBoxSW.x, y - m.bBoxNE.y, x + m.bBoxNE.x, y - m.bBoxSW.y)
            }
    }

    /** A straight line with flat (butt) ends. */
    data class LineItem(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val thickness: Float,
        override val owner: ElementRef? = null,
    ) : LayoutItem

    /** Plain text such as the title, drawn with the UI text font. [y] is the baseline. */
    data class TextItem(
        val text: String,
        val x: Float,
        val y: Float,
        val size: Float,
        val align: TextAlign,
        override val owner: ElementRef? = null,
    ) : LayoutItem
}

enum class TextAlign { LEFT, CENTER, RIGHT }

/** A tappable area. */
data class HitTarget(val ref: ElementRef, val bounds: Rect)

/** Where a measure sits on the page, for mapping taps to musical positions. */
data class MeasureSlot(val measureId: ElementId, val left: Float, val right: Float)

/** One line of music (a single staff, for now). */
data class SystemLayout(val staffTop: Float, val left: Float, val right: Float, val measures: List<MeasureSlot>) {
    /** y of the staff position [staffStep] (0 = bottom line, 8 = top line). */
    fun yOf(staffStep: Int): Float = Staff.y(staffTop, staffStep)

    /** The nearest staff position to [y]. */
    fun staffStepAt(y: Float): Int = Staff.stepAt(staffTop, y)
}

data class PageLayout(
    val width: Float,
    val height: Float,
    val items: List<LayoutItem>,
    val hitTargets: List<HitTarget>,
    val systems: List<SystemLayout>,
) {
    /**
     * The target tapped at (x, y). Each target's tap area is its bounds grown to at least [minTargetSize] staff
     * spaces each way, so small symbols such as noteheads still meet the minimum touch-target size (the renderer
     * passes 48dp converted to staff spaces at the current zoom). Where tap areas overlap, the target whose
     * symbol is nearest wins; among equally near ones (e.g. a tap inside both), the smaller wins.
     */
    fun hitTest(x: Float, y: Float, minTargetSize: Float = DEFAULT_MIN_TARGET_SIZE): HitTarget? = hitTargets
        .filter { it.bounds.atLeast(minTargetSize).contains(x, y) }
        .minWithOrNull(compareBy({ it.bounds.distanceTo(x, y) }, { it.bounds.width * it.bounds.height }))

    companion object {
        /** For callers with no screen, such as tests. The renderer passes 48dp at the current zoom instead. */
        const val DEFAULT_MIN_TARGET_SIZE = 2f
    }
}

data class ScoreLayout(val pages: List<PageLayout>) {
    /**
     * Every selectable element once, in reading order: page by page, line by line, left to right,
     * and bottom to top within a chord. Reminder clefs and keys at the start of later lines refer
     * back to the measure that set them, so they appear only where they were first drawn.
     */
    val navigationOrder: List<ElementRef> by lazy {
        pages.flatMap { page -> page.hitTargets.map { it.ref } }.distinct()
    }

    /** The page and bounds where [ref] is first drawn, or null if it isn't drawn. */
    fun locate(ref: ElementRef): Pair<Int, Rect>? {
        pages.forEachIndexed { i, page ->
            page.hitTargets.firstOrNull { it.ref == ref }?.let { return i to it.bounds }
        }
        return null
    }
}
