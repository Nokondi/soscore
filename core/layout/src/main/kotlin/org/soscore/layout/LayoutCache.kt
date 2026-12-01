package org.soscore.layout

import org.soscore.model.Clef
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature

/*
 * What one layout keeps for the next, so that after an edit only what changed is planned and drawn again.
 *
 * The score model is immutable, and an edit replaces only the objects on the path to what changed, so an
 * unchanged measure is the same object in the old and new score. Keys compare measures by identity, which is
 * quick however much a measure holds, and compare everything else a measure's layout depends on by value.
 */

/** Wraps [value] so it equals only the very same object. */
private class Same(val value: Any?) {
    override fun equals(other: Any?): Boolean = other is Same && other.value === value
    override fun hashCode(): Int = System.identityHashCode(value)
}

/**
 * A [Context] as a key: by value, except the measures that set its clef, key and time, which are compared by
 * identity rather than by their whole content.
 */
private data class ContextKey(
    val clef: Clef,
    val key: KeySignature,
    val time: TimeSignature,
    val sources: List<Same>,
    val changed: List<Boolean>,
    val previousKey: KeySignature,
) {
    constructor(c: Context) : this(
        c.clef,
        c.key,
        c.time,
        listOf(Same(c.clefSource), Same(c.keySource), Same(c.timeSource)),
        listOf(c.clefChanged, c.keyChanged, c.timeChanged),
        c.previousKey,
    )
}

private fun Context?.asKey(): ContextKey? = this?.let(::ContextKey)

/** Everything a measure's plan depends on, on every staff. */
private fun planKey(inputs: List<StaffInput>): Any =
    inputs.map { listOf(Same(it.measure), it.staffInPart, it.ctx.asKey(), it.tiedIn) }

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
 * Everything the drawing of line [sys] depends on: its measures and the ones either side of it (ties run in from
 * the measure before and out to the one after, and a clef change in the one after is warned of at the end of the
 * line), the clef, key and time on each staff, the barlines, and the part names.
 */
internal fun LayoutPlan.systemKey(sys: SystemPlan): Any {
    val range = sys.measureIndices
    val measures = (range.first - 1..range.last + 1).flatMap { i ->
        staves.indices.flatMap { s -> listOf(Same(measure(s, i)), ctx(s, i).asKey()) }
    }
    val barlines = range.flatMap { i -> parts.map { endBarline(it, i) } }
    val names = parts.map { listOf(it.name, it.abbreviation, it.staves) }
    return listOf(sys.firstLine, sys.lastLine, range.count(), measures, barlines, names)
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
