package org.soscore.layout

/*
 * What one layout keeps for the next, so that after an edit only what changed is planned and drawn again.
 *
 * The score model is immutable, and an edit replaces only the objects on the path to what changed, so an
 * unchanged measure is the same object in the old and new score. Keys compare measures by identity, which is
 * quick however much a measure holds, and compare everything else a measure's layout depends on by value,
 * including each [Context], which names the measures that set its clef, key and time by their stable IDs.
 */

/** Wraps [value] so it equals only the very same object. */
private class Same(val value: Any?) {
    override fun equals(other: Any?): Boolean = other is Same && other.value === value
    override fun hashCode(): Int = System.identityHashCode(value)
}

/** Everything a measure's plan depends on, on every staff. */
private fun planKey(inputs: List<StaffInput>): Any =
    inputs.map { listOf(Same(it.measure), it.staffInPart, it.ctx, it.tiedIn) }

/** The measure plans of the last layout, reused for measures whose plan would come out the same. */
internal class PlanCache {
    private var previous = HashMap<Any, MeasurePlan>()
    private var current = HashMap<Any, MeasurePlan>()

    /** How many measures the last layout planned afresh. */
    var planned: Int = 0
        private set

    fun plan(inputs: List<StaffInput>): MeasurePlan {
        val key = planKey(inputs)
        val plan = current[key] ?: previous[key] ?: MeasurePlanner.plan(inputs).also { planned++ }
        current[key] = plan
        return plan
    }

    /** Starts a layout: what the last one planned is kept until [finish]. */
    fun start() {
        current = HashMap()
        planned = 0
    }

    /** Ends a layout, keeping only what it used. */
    fun finish() {
        previous = current
        current = HashMap()
    }
}

/**
 * The pages the last layout made, reused for a page with the same placed lines of music and text again. An edit
 * usually changes one page, and an unchanged page staying the same object lets the screen keep what it drew of it.
 */
internal class PageCache {
    private var previous = HashMap<List<Any?>, PageLayout>()
    private var current = HashMap<List<Any?>, PageLayout>()

    /**
     * A page of [options]'s size holding [systems], placed, with any text [above] and [below] them, such as the title
     * and copyright. Its symbols are in that order, which is the order screen readers read them in.
     */
    fun page(
        options: LayoutOptions,
        systems: List<DrawnSystem>,
        above: Drawn? = null,
        below: Drawn? = null,
    ): PageLayout {
        val key = listOf(options.pageWidth, options.pageHeight, systems.map(::Same), above?.items, below?.items)
        val page = current[key] ?: previous[key] ?: run {
            val parts = listOfNotNull(above?.part) + systems.map { it.part } + listOfNotNull(below?.part)
            PageLayout(
                options.pageWidth,
                options.pageHeight,
                parts.flatMap { it.items },
                parts.flatMap { it.hitTargets },
                systems.map { it.layout },
                parts,
            )
        }
        current[key] = page
        return page
    }

    fun start() {
        current = HashMap()
    }

    fun finish() {
        previous = current
        current = HashMap()
    }
}

/**
 * Everything the drawing of line [sys] depends on: its measures and the ones either side of it (ties run in from
 * the measure before and out to the one after, and a clef change in the one after is warned of at the end of the
 * line), the clef, key and time on each staff, the barlines, the part names, and the slurs it shows some of, which
 * can start and end lines away, as can the ending brackets it shows some of, and its lyrics' hyphens and extenders.
 */
internal fun LayoutPlan.systemKey(sys: SystemPlan): Any {
    val range = sys.measureIndices
    val measures = (range.first - 1..range.last + 1).flatMap { i ->
        staves.indices.flatMap { s -> listOf(Same(measure(s, i)), ctx(s, i)) }
    }
    val barlines = range.flatMap { i -> parts.map { endBarline(it, i) } }
    val names = parts.map { listOf(it.name, it.abbreviation, it.staves) }
    val slurs = staves.indices.map { s -> slurs(s, range).map { it.key } }
    val hairpins = staves.indices.map { s -> hairpins(s, range).map { it.key } + pedals(s, range).map { it.key } }
    val words = staves.indices.map { s -> lyrics[s].key(range) }
    // Each bracket over the line: where on it it starts and ends, or that it runs on from the line before or into
    // the next (drawn open at that end), its numbers, and the measure it starts on, lines away perhaps, which owns it.
    val first = parts.firstOrNull()?.measures.orEmpty()
    val endings = endingBrackets.filter { it.first <= range.last && it.last >= range.first }.map {
        listOf(it.first - range.first, it.last - range.first, it.ending, first[it.first].id)
    }
    val lines = listOf(slurs, hairpins, words, endings)
    return listOf(sys.firstLine, sys.lastLine, range.count(), measures, barlines, names, lines)
}

/** The lines of music the last layout drew, reused for lines that would be drawn the same. */
internal class SystemCache {
    private var previous = HashMap<Any, DrawnSystem>()
    private var current = HashMap<Any, DrawnSystem>()

    /** How many lines the last layout drew afresh. */
    var drawn: Int = 0
        private set

    fun draw(key: Any, draw: () -> DrawnSystem): DrawnSystem {
        val system = current[key] ?: previous[key] ?: draw().also { drawn++ }
        current[key] = system
        return system
    }

    fun start() {
        current = HashMap()
        drawn = 0
    }

    fun finish() {
        previous = current
        current = HashMap()
    }
}

/**
 * The lines of music the last layout placed on its pages, reused for a line placed at the same height again: most
 * lines don't move when one is edited, and moving one copies everything on it.
 */
internal class PlacedCache {
    private var previous = HashMap<Pair<Same, Float>, DrawnSystem>()
    private var current = HashMap<Pair<Same, Float>, DrawnSystem>()

    /** [system] moved down to [top]. */
    fun place(system: DrawnSystem, top: Float): DrawnSystem {
        val key = Same(system) to top
        val placed = current[key] ?: previous[key] ?: system.movedDown(top)
        current[key] = placed
        return placed
    }

    fun start() {
        current = HashMap()
    }

    fun finish() {
        previous = current
        current = HashMap()
    }
}
