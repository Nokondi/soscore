package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph

/** A line of music to draw: its measures, and whether it is the score's first or last line. */
internal class SystemPlan(val measureIndices: IntRange, val firstLine: Boolean, val lastLine: Boolean)

/** A line of music once drawn: what to draw, what can be tapped (in reading order), and where things are. */
internal class DrawnSystem(val items: List<LayoutItem>, val hits: List<HitTarget>, val layout: SystemLayout)

/** Where measure [index] sits on its line. Shared by every staff, so their notes line up. */
private class MeasureGeometry(
    val index: Int,
    val left: Float,
    /** Key and time changes at the start of the measure, or null at the start of a line, where none are drawn. */
    val changes: AttributeColumns?,
    /** The x of each of the measure's columns of events. */
    val columnX: List<Float>,
    /** Where the events start and end; measure rests are centred between them. */
    val contentLeft: Float,
    val contentRight: Float,
    /** The barline at the end of the measure. */
    val right: Float,
)

/**
 * Draws one line of music: every staff, top to bottom, aligned measure by measure.
 *
 * Staves are drawn one after another, each starting with its label (an [ElementRef.StaffRef] over the part name),
 * so the tap targets, and the reading order taken from them, go staff by staff. Barlines run through the staves
 * of each part, braces join the staves of a grand staff, and a line with several staves starts with a barline
 * through them all.
 */
internal class SystemDrawer(private val plan: LayoutPlan, private val options: LayoutOptions) {

    fun draw(sys: SystemPlan, top: Float): DrawnSystem {
        val tops = plan.staffTops(top)
        val indent = plan.indent(sys.firstLine)
        val left = options.margin + indent
        val first = sys.measureIndices.first
        val start = AttributeColumns.atStart(left, plan.contexts(first))
        val stretch = stretchFactor(sys, available = options.pageWidth - options.margin - start.end)
        var x = start.end
        val measures = sys.measureIndices.map { i -> geometry(i, x, i == first, stretch).also { x = it.right } }
        val right = x

        val items = mutableListOf<LayoutItem>()
        val hits = mutableListOf<HitTarget>()
        plan.staves.forEachIndexed { s, info ->
            val d = StaffDrawer(tops[s], info.staffInPart)
            label(d, s, sys, Rect(left - maxOf(indent, MIN_LABEL_WIDTH), tops[s], left, tops[s] + Staff.HEIGHT))
            plan.ctx(s, first)?.let { d.attributes(start, it, atStart = true) }
            for (g in measures) staffMeasure(d, s, g)
            d.staffLines(left, right)
            items += d.items
            hits += d.hits
        }
        val lines = StaffDrawer(top)
        connect(lines, tops, left, measures, sys.firstLine)
        items += lines.items

        val slots = plan.staves.mapIndexed { s, info -> StaffSlot(info.partIndex, info.staffInPart, tops[s]) }
        val measureSlots = measures.mapNotNull { g ->
            plan.parts.firstOrNull()?.measures?.getOrNull(g.index)?.let { MeasureSlot(it.id, g.left, g.right) }
        }
        return DrawnSystem(items, hits, SystemLayout(slots, left, right, measureSlots))
    }

    /**
     * How much to multiply each column's natural spacing by so the line fills [available].
     * A short last line keeps its natural spacing.
     */
    private fun stretchFactor(sys: SystemPlan, available: Float): Float {
        val first = sys.measureIndices.first
        val natural = sys.measureIndices.sumOf { plan.naturalWidth(it, it == first).toDouble() }.toFloat()
        val springs = sys.measureIndices.sumOf { plan.measures[it].springTotal.toDouble() }.toFloat()
        return if (sys.lastLine && natural / available < MIN_FILL_TO_JUSTIFY_LAST_LINE) {
            1f
        } else {
            1f + (available - natural) / springs.coerceAtLeast(Float.MIN_VALUE)
        }
    }

    private fun geometry(i: Int, x0: Float, firstInSystem: Boolean, stretch: Float): MeasureGeometry {
        var x = x0 + Engraving.MEASURE_PAD_LEFT
        val changes = if (firstInSystem) null else AttributeColumns.changes(x, plan.contexts(i)).also { x = it.end }
        val contentLeft = x
        val columnX = plan.measures[i].columns.map { column ->
            x += column.leftWidth
            val at = x
            x += column.justifiedRight(stretch)
            at
        }
        val contentRight = x
        x += plan.clefChangesWidth(i)
        return MeasureGeometry(i, x0, changes, columnX, contentLeft, contentRight, x + Engraving.MEASURE_PAD_RIGHT)
    }

    /** The label starting staff [s]'s run on this line: a tap target over its part name, read as a heading. */
    private fun label(d: StaffDrawer, s: Int, sys: SystemPlan, bounds: Rect) {
        val part = plan.staves[s].part
        val first = part.measures.getOrNull(sys.measureIndices.first) ?: return
        val last = part.measures.getOrNull(minOf(sys.measureIndices.last, part.measures.lastIndex)) ?: return
        d.hits += HitTarget(ElementRef.StaffRef(part.id, d.staff, first.id, last.id), bounds)
    }

    /** Staff [s]'s part of one measure: key and time changes, events, a measure rest, and a clef change. */
    private fun staffMeasure(d: StaffDrawer, s: Int, g: MeasureGeometry) {
        val ctx = plan.ctx(s, g.index) ?: return
        g.changes?.let { d.attributes(it, ctx, atStart = false) }
        val measure = plan.measures[g.index]
        measure.measureRests[s]?.let { rest ->
            val width = Bravura.metrics(NotationRules.restGlyph(rest.event.duration.value)).width
            d.rest(rest, (g.contentLeft + g.contentRight - width) / 2)
        }
        measure.columns.forEachIndexed { c, column ->
            for (entry in column.entries) {
                if (entry.staff != s) continue
                when (val p = entry.plan) {
                    is NoteEventPlan -> d.noteEvent(p, g.columnX[c])
                    is RestEventPlan -> d.rest(p, g.columnX[c])
                }
            }
        }
        plan.ctx(s, g.index + 1)?.takeIf { it.clefChanged }?.let { d.clefChange(g.contentRight, it) }
    }

    /**
     * What joins the staves: barlines through each part's staves, a barline through every staff at the start of a
     * line with more than one, braces for grand staves, and part names.
     */
    private fun connect(
        d: StaffDrawer,
        tops: List<Float>,
        left: Float,
        measures: List<MeasureGeometry>,
        first: Boolean,
    ) {
        val byPart = plan.staves.indices.groupBy { plan.staves[it].partIndex }
        for ((p, staves) in byPart) {
            val top = tops[staves.first()]
            val bottom = tops[staves.last()]
            for (g in measures) d.barline(g.right, top, bottom, final = g.index == plan.measureCount - 1)
            if (staves.size > 1) brace(d, left, bottom)
            name(d, PartNames.label(plan.parts[p], first), left, (top + bottom + Staff.HEIGHT) / 2)
        }
        if (tops.size > 1) {
            val thin = d.defaults.thinBarlineThickness
            d.barline(left + thin, tops.first(), tops.last(), final = false)
        }
    }

    /** A brace left of the line, from the top of a grand staff to the bottom of its lower staff at [bottom]. */
    private fun brace(d: StaffDrawer, left: Float, bottom: Float) {
        val scale = plan.braceScale
        val x = left - PartNames.BRACE_GAP - Bravura.metrics(Glyph.Brace).advance * scale
        d.glyph(Glyph.Brace, x, Staff.y(bottom, Staff.BOTTOM_LINE), owner = null, scale = scale)
    }

    /** A part's name, right-aligned left of the line (and its brace), centred on its staves at [middle]. */
    private fun name(d: StaffDrawer, label: String, left: Float, middle: Float) {
        if (label.isEmpty()) return
        val x = left - plan.braceSpace - PartNames.NAME_GAP
        d.items += TextItem(label, x, middle + PartNames.SIZE * TEXT_CENTER, PartNames.SIZE, TextAlign.RIGHT)
    }

    private companion object {
        /** A last line filled less than this much is left at its natural width instead of being stretched. */
        const val MIN_FILL_TO_JUSTIFY_LAST_LINE = 0.75f

        /** The narrowest a staff label's tap target is, where a line has no part names. */
        const val MIN_LABEL_WIDTH = 3f

        /** Drop from the middle of the staves to a name's baseline, as a fraction of its size, to centre it. */
        const val TEXT_CENTER = 0.35f
    }
}
