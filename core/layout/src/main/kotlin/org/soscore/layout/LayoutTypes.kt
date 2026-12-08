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

    /** Note [noteIndex] of grace note (or grace chord) [grace], counted from the first, before the note [eventId]. */
    data class GraceRef(val eventId: ElementId, val grace: Int, val noteIndex: Int = 0) : ElementRef

    /**
     * A clef, key signature or time signature set on a measure, as drawn on one of its part's staves ([staff],
     * counted from 0 at the top). A grand staff draws the key on both staves, and each is visited in turn.
     */
    data class AttributeRef(val measureId: ElementId, val kind: AttributeKind, val staff: Int = 0) : ElementRef

    /**
     * One staff of a part on one line of music, from measure [firstMeasureId] to [lastMeasureId]. It starts the
     * staff's run in reading order, so screen-reader users hear which staff they're on, and can jump between
     * staves by heading.
     */
    data class StaffRef(
        val partId: ElementId,
        val staff: Int,
        val firstMeasureId: ElementId,
        val lastMeasureId: ElementId,
    ) : ElementRef

    /** Text on the first page from the score's details: the title, a credit, or the copyright. */
    data class TextRef(val kind: TextKind) : ElementRef

    /**
     * The barline at the end of a measure ([start] false), or the start-repeat sign at its start ([start] true),
     * as drawn on staff [staff] of the part. Only barlines other than plain ones can be selected.
     */
    data class BarlineRef(val measureId: ElementId, val start: Boolean, val staff: Int = 0) : ElementRef

    /** The syllable of verse [verse] sung to the note or chord [eventId]. */
    data class LyricRef(val eventId: ElementId, val verse: Int) : ElementRef

    /** A dynamic, text or tempo mark. */
    data class DirectionRef(val directionId: ElementId) : ElementRef

    /** A first, second or later ending's bracket, by the first part's measure it starts on. */
    data class EndingRef(val measureId: ElementId) : ElementRef

    /**
     * A range of whole measures on a run of staves: from measure [anchorMeasureId] to [focusMeasureId] (the first
     * part's IDs, which every part's measures line up with), and from staff [anchorStaff] to [focusStaff], counted
     * down the score from 0 across every part's staves. The anchor is where the range was started; the focus is the
     * end that moves as it's extended, either side of it.
     */
    data class RangeRef(
        val anchorMeasureId: ElementId,
        val focusMeasureId: ElementId,
        val anchorStaff: Int,
        val focusStaff: Int,
    ) : ElementRef
}

/** The kinds of text on the first page. */
enum class TextKind { TITLE, SUBTITLE, COMPOSER, LYRICIST, COPYRIGHT }

enum class AttributeKind { CLEF, KEY, TIME }

/** Something to draw. */
sealed interface LayoutItem {
    val owner: ElementRef?

    /**
     * A SMuFL glyph whose origin (baseline, left edge) is at ([x], [y]), drawn at [scale] times its normal size.
     * Only braces are scaled, to the height of the staves they join.
     */
    data class GlyphItem(
        val glyph: Glyph,
        val x: Float,
        val y: Float,
        override val owner: ElementRef? = null,
        val scale: Float = 1f,
    ) : LayoutItem {
        val bounds: Rect
            get() {
                val m = Bravura.metrics(glyph)
                return Rect(
                    x + m.bBoxSW.x * scale,
                    y - m.bBoxNE.y * scale,
                    x + m.bBoxNE.x * scale,
                    y - m.bBoxSW.y * scale,
                )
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

    /**
     * A tie: a curve from ([x1], [y1]) to ([x2], [y2]) that bows [height] away from the straight line between
     * them, upward where [height] is negative. The ends differ in height where a clef change between the notes
     * moves their pitch on the staff. It is [thickness] thick at its middle, tapering to a point at each end.
     */
    data class CurveItem(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val height: Float,
        val thickness: Float,
        override val owner: ElementRef? = null,
    ) : LayoutItem

    /**
     * A wavy line from ([x1], [y1]) to ([x2], [y2]), as an arpeggio or a glissando is drawn: it waves [amplitude] to
     * each side of the straight line between them, a whole wave every [wavelength], and is [thickness] thick.
     */
    data class WavyLineItem(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val amplitude: Float,
        val wavelength: Float,
        val thickness: Float,
        override val owner: ElementRef? = null,
    ) : LayoutItem

    /** Text such as the title or a tempo mark, drawn with a serif text font. [y] is the baseline. */
    data class TextItem(
        val text: String,
        val x: Float,
        val y: Float,
        val size: Float,
        val align: TextAlign,
        override val owner: ElementRef? = null,
        val style: TextStyle = TextStyle.PLAIN,
    ) : LayoutItem
}

enum class TextAlign { LEFT, CENTER, RIGHT }

/** Tempo marks are bold and expression text such as "dolce" is italic, as engravers set them. */
enum class TextStyle { PLAIN, ITALIC, BOLD }

/** A tappable area. */
data class HitTarget(val ref: ElementRef, val bounds: Rect)

/** Some of a page's symbols, such as one line of music: what's drawn and what can be tapped. */
data class PagePart(val items: List<LayoutItem>, val hitTargets: List<HitTarget>)

/**
 * Where a measure sits on the page, for mapping taps to musical positions, and where each moment of it is across the
 * page ([positions]), the same on every staff.
 */
data class MeasureSlot(
    val measureId: ElementId,
    val left: Float,
    val right: Float,
    val positions: TickPositions = TickPositions(emptyList(), emptyList(), 0, left, right),
)

/**
 * Where each moment of a measure is across the page: its columns of events start at [starts] ticks, at [xs], and its
 * events run from [contentLeft] to [contentRight], which the measure's [end] tick reaches.
 */
data class TickPositions(
    val starts: List<Int>,
    val xs: List<Float>,
    val end: Int,
    val contentLeft: Float,
    val contentRight: Float,
) {
    /**
     * The x of [offset] ticks into the measure: a column's x where one starts there, else in proportion between
     * the columns either side, or the end of the events.
     */
    fun xAt(offset: Int): Float {
        val after = starts.indexOfFirst { it >= offset }.takeIf { it >= 0 } ?: starts.size
        if (after < starts.size && starts[after] == offset) return xs[after]
        if (after == 0) return contentLeft
        val before = after - 1
        val (endTime, endX) = if (after < starts.size) starts[after] to xs[after] else end to contentRight
        val span = (endTime - starts[before]).coerceAtLeast(1)
        return xs[before] + (endX - xs[before]) * (offset - starts[before]) / span
    }
}

/** Where a moment on one staff is on the page: page [page], at [x] on [staff]. */
data class StaffPoint(val page: Int, val x: Float, val staff: StaffSlot)

/** One staff on a line of music: staff [staff] (from 0 at the top) of part [part] (from 0). */
data class StaffSlot(val part: Int, val staff: Int, val top: Float) {
    /** y of the staff position [staffStep] (0 = bottom line, 8 = top line). */
    fun yOf(staffStep: Int): Float = Staff.y(top, staffStep)

    /** The nearest staff position to [y]. */
    fun staffStepAt(y: Float): Int = Staff.stepAt(top, y)

    /** The staff positions of the ledger lines a note at [staffStep] needs, if it's above or below the staff. */
    fun ledgerLines(staffStep: Int): List<Int> = Staff.ledgerLines(staffStep)

    val bottom: Float get() = top + Staff.HEIGHT
}

/** One line of music: every part's staves, top to bottom, sharing the measures' positions. */
data class SystemLayout(
    val staves: List<StaffSlot>,
    val left: Float,
    val right: Float,
    val measures: List<MeasureSlot>,
) {
    val top: Float get() = staves.first().top
    val bottom: Float get() = staves.last().bottom
}

data class PageLayout(
    val width: Float,
    val height: Float,
    val items: List<LayoutItem>,
    val hitTargets: List<HitTarget>,
    val systems: List<SystemLayout>,
    /**
     * The page's symbols in the groups that change together: the title, each line of music, and the copyright,
     * which between them hold [items] and [hitTargets], in order. A line an edit didn't change keeps its part as
     * the same object, so the screen can keep what it drew of it.
     */
    val parts: List<PagePart> = listOf(PagePart(items, hitTargets)),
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

/** Where a range is drawn on one line of music: page [page], [bounds], and whether its [focus] measure is there. */
data class RangeRect(val page: Int, val bounds: Rect, val focus: Boolean)

data class ScoreLayout(val pages: List<PageLayout>) {
    /**
     * Where [range] is drawn: a box on each line of music it reaches, around its measures there, from the top of
     * its top staff to the bottom of its bottom staff.
     */
    fun rangeRects(range: ElementRef.RangeRef): List<RangeRect> {
        val ends = setOf(range.anchorMeasureId, range.focusMeasureId)
        val staves = minOf(range.anchorStaff, range.focusStaff)..maxOf(range.anchorStaff, range.focusStaff)
        var inside = false
        val rects = mutableListOf<RangeRect>()
        pages.forEachIndexed { p, page ->
            for (system in page.systems) {
                // In reading order, the range starts at whichever end comes first and stops at the other.
                val within = system.measures.filter { slot ->
                    val end = slot.measureId in ends
                    val taken = inside || end
                    if (end) inside = !inside && ends.size > 1
                    taken
                }
                val rows = system.staves.filterIndexed { i, _ -> i in staves }
                if (within.isEmpty() || rows.isEmpty()) continue
                val bounds = Rect(within.first().left, rows.first().top, within.last().right, rows.last().bottom)
                rects += RangeRect(p, bounds, within.any { it.measureId == range.focusMeasureId })
            }
        }
        return rects
    }

    /**
     * Every selectable element once, in reading order: page by page, line by line, then staff by staff from the
     * top, each staff starting with its label ([ElementRef.StaffRef]), then left to right, and bottom to top
     * within a chord. Reminder clefs and keys at the start of later lines refer back to the measure that set
     * them, so they appear only where they were first drawn.
     */
    val navigationOrder: List<ElementRef> by lazy {
        pages.flatMap { page -> page.hitTargets.map { it.ref } }.distinct()
    }

    /**
     * Hit target [index] on page [page], numbered through the whole score, page after page, from 0: however many
     * targets a page holds, as the continuous view's one page holds the whole score's.
     */
    fun targetNumber(page: Int, index: Int): Int = targetStarts[page] + index

    /** The page and index on it of the hit target numbered [number] (see [targetNumber]), or null if there's none. */
    fun targetAt(number: Int): Pair<Int, Int>? {
        if (number < 0 || number >= targetStarts.last()) return null
        // The last page starting at or before it: pages with no targets share their start with the next.
        var low = 0
        var high = pages.lastIndex
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (targetStarts[middle] <= number) low = middle else high = middle - 1
        }
        return low to number - targetStarts[low]
    }

    /** Where each page's targets start in [targetNumber]'s numbering, and, last, how many there are in all. */
    private val targetStarts: IntArray by lazy {
        IntArray(pages.size + 1).also { starts ->
            pages.forEachIndexed { i, page -> starts[i + 1] = starts[i] + page.hitTargets.size }
        }
    }

    /**
     * Whether hit target [index] on page [page] repeats an element drawn before it: a reminder clef or key at the
     * start of a later line, which refers back to the measure that set it.
     */
    fun isReminder(page: Int, index: Int): Boolean = (page to index) in reminders

    private val reminders: Set<Pair<Int, Int>> by lazy {
        val seen = mutableSetOf<ElementRef>()
        buildSet {
            pages.forEachIndexed { p, page ->
                page.hitTargets.forEachIndexed { i, target -> if (!seen.add(target.ref)) add(p to i) }
            }
        }
    }

    /**
     * Where [offset] ticks into measure [measureId] of the first part is drawn on staff [staff] of part [part], or null
     * if it isn't. Every part's measures line up with the first part's, so its measure IDs find any part's.
     */
    fun pointAt(measureId: ElementId, part: Int, staff: Int, offset: Int): StaffPoint? {
        pages.forEachIndexed { i, page ->
            for (system in page.systems) {
                val slot = system.measures.firstOrNull { it.measureId == measureId } ?: continue
                val staffSlot = system.staves.firstOrNull { it.part == part && it.staff == staff } ?: return null
                return StaffPoint(i, slot.positions.xAt(offset), staffSlot)
            }
        }
        return null
    }

    /** The page and bounds where [ref] is first drawn, or null if it isn't drawn: a range by its focus measure. */
    fun locate(ref: ElementRef): Pair<Int, Rect>? {
        if (ref is ElementRef.RangeRef) return rangeRects(ref).firstOrNull { it.focus }?.let { it.page to it.bounds }
        pages.forEachIndexed { i, page ->
            page.hitTargets.firstOrNull { it.ref == ref }?.let { return i to it.bounds }
        }
        return null
    }
}
