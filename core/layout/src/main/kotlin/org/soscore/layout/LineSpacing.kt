package org.soscore.layout

/** Where measure [index] sits on its line, planned as [plan]. Shared by every staff, so their notes line up. */
internal class MeasureGeometry(
    val index: Int,
    private val plan: MeasurePlan,
    val left: Float,
    /** Key and time changes at the start of the measure, or null at the start of a line, where none are drawn. */
    val changes: AttributeColumns?,
    /** Where a start-repeat sign begins, or null if the measure doesn't start a repeat. */
    val startRepeatX: Float?,
    /** Whether the start-repeat sign sits on the barline before the measure, replacing it. */
    val startRepeatOnBarline: Boolean,
    /** The x of each of the measure's columns of events. */
    val columnX: List<Float>,
    /** Where the events start and end; measure rests are centred between them. */
    val contentLeft: Float,
    val contentRight: Float,
    /** The barline at the end of the measure. */
    val right: Float,
) {
    /** The first column starting at or after [offset] ticks, or the column count if none does. */
    fun columnAtOrAfter(offset: Int): Int =
        plan.columns.indexOfFirst { it.start >= offset }.takeIf { it >= 0 } ?: plan.columns.size

    /**
     * The x of [offset] ticks into the measure: a column's x where one starts there, else in proportion between
     * the columns either side, or the end of the events.
     */
    fun xAt(offset: Int): Float {
        val columns = plan.columns
        val after = columnAtOrAfter(offset)
        if (after < columns.size && columns[after].start == offset) return columnX[after]
        if (after == 0) return contentLeft
        val before = after - 1
        val (endTime, endX) = if (after <
            columns.size
        ) {
            columns[after].start to columnX[after]
        } else {
            plan.end to contentRight
        }
        val span = (endTime - columns[before].start).coerceAtLeast(1)
        return columnX[before] + (endX - columnX[before]) * (offset - columns[before].start) / span
    }
}

/**
 * What comes before the events of measure [i], whose left barline is at [x0]: key and time changes, unless it
 * starts a line, and a start-repeat sign. Planning and drawing both use this, so a measure is planned as wide as
 * it's drawn.
 */
internal class MeasureOpening(plan: LayoutPlan, i: Int, x0: Float, firstInSystem: Boolean) {
    /** Key and time changes at the start of the measure, or null at the start of a line, where none are drawn. */
    val changes: AttributeColumns?

    /** Where a start-repeat sign begins, or null if the measure doesn't start a repeat. */
    val startRepeatX: Float?

    /** Whether the start-repeat sign sits on the barline before the measure, replacing it. */
    val startRepeatOnBarline: Boolean

    /** Where the events start. */
    val contentLeft: Float

    init {
        var x = x0 + Engraving.MEASURE_PAD_LEFT
        changes = if (firstInSystem) null else AttributeColumns.changes(x, plan.contexts(i)).also { x = it.end }
        // A start repeat sits on the barline, its thick line covering it, unless a line start or a key or time
        // change comes first; then it follows them.
        val repeat = plan.startsRepeat(i)
        startRepeatOnBarline = repeat && !firstInSystem && changes?.keyX == null && changes?.timeX == null
        startRepeatX = if (repeat) {
            (if (startRepeatOnBarline) x0 - Barlines.thick else x).also {
                x = maxOf(x, it + Barlines.startRepeatWidth + Engraving.MEASURE_PAD_LEFT)
            }
        } else {
            null
        }
        contentLeft = x
    }
}

/** Spaces the measures of a line of music across the page. */
internal class LineSpacing(private val plan: LayoutPlan) {

    /** The measures of [sys], starting at [x0], stretched to fill [available]. */
    fun measures(sys: SystemPlan, x0: Float, available: Float): List<MeasureGeometry> {
        val first = sys.measureIndices.first
        val stretch = stretchFactor(sys, available)
        var x = x0
        return sys.measureIndices.map { i -> geometry(i, x, i == first, stretch).also { x = it.right } }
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
        val opening = MeasureOpening(plan, i, x0, firstInSystem)
        val contentLeft = opening.contentLeft
        var x = contentLeft
        val measure = plan.measures[i]
        val columnX = measure.columns.map { column ->
            x += column.leftWidth
            val at = x
            x += column.justifiedRight(stretch)
            at
        }
        val contentRight = x
        x += plan.clefChangesWidth(i)
        val right = x + Engraving.MEASURE_PAD_RIGHT + plan.endRoom(i)
        return MeasureGeometry(
            i, measure, x0, opening.changes, opening.startRepeatX, opening.startRepeatOnBarline,
            columnX, contentLeft, contentRight, right,
        )
    }

    private companion object {
        /** A last line filled less than this much is left at its natural width instead of being stretched. */
        const val MIN_FILL_TO_JUSTIFY_LAST_LINE = 0.75f
    }
}
