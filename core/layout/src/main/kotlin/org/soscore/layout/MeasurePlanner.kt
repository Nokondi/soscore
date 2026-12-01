package org.soscore.layout

import kotlin.math.abs
import org.soscore.layout.smufl.Bravura
import org.soscore.model.AccidentalState
import org.soscore.model.Clef
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.TimeSignature

/** The clef, key and time in effect at a measure, and which of them the measure changes. */
internal data class Context(
    val clef: Clef,
    val key: KeySignature,
    val time: TimeSignature,
    /** Measures that last set each attribute, so reminder clefs and keys can be selected. */
    val clefSource: Measure,
    val keySource: Measure,
    val timeSource: Measure,
    /** Whether this measure itself changes the attribute. */
    val clefChanged: Boolean,
    val keyChanged: Boolean,
    val timeChanged: Boolean,
    /** The key in force before this measure, so a key change can cancel accidentals it drops. */
    val previousKey: KeySignature = KeySignature.C_MAJOR,
)

internal class NotePlan(
    val index: Int,
    val staffStep: Int,
    val accidental: Int?,
    var displaced: Boolean = false,
    var accidentalColumn: Int = 0,
)

/** An event with the horizontal space it needs, before it is placed on a line. */
internal sealed interface EventPlan {
    val event: Event

    /** Space needed left of the note column (accidentals, displaced heads). */
    val leftWidth: Float

    /** Minimum space needed right of the note column (heads, dots, flags). */
    val rightWidth: Float

    /** Natural spacing for this duration; stretches during justification. */
    val spring: Float

    val naturalWidth: Float get() = leftWidth + maxOf(spring, rightWidth)

    /**
     * Space right of the note column once the line is justified: the natural space plus this event's share of the
     * line's extra space (`spring * (stretch - 1)`). This matches how the stretch factor is worked out, so a
     * justified line ends exactly at the margin even when [rightWidth] is wider than [spring], as for short notes.
     * It never shrinks below [rightWidth], so a line too full for the page can't make symbols overlap.
     */
    fun justifiedRight(stretch: Float): Float =
        (maxOf(spring, rightWidth) + spring * (stretch - 1f)).coerceAtLeast(rightWidth)
}

internal class NoteEventPlan(
    override val event: NoteEvent,
    val notes: List<NotePlan>,
    val stemUp: Boolean,
    override val leftWidth: Float,
    override val rightWidth: Float,
    override val spring: Float,
) : EventPlan {
    val hasStem: Boolean get() = event.duration.value != NoteValue.WHOLE

    /** Displaced heads go left of the stem on down-stems, right of it otherwise. */
    val displacedLeft: Boolean get() = notes.any { it.displaced } && hasStem && !stemUp
    val displacedRight: Boolean get() = notes.any { it.displaced } && !displacedLeft
}

internal class RestEventPlan(
    override val event: RestEvent,
    override val rightWidth: Float,
    override val spring: Float,
) : EventPlan {
    override val leftWidth: Float get() = 0f
}

internal class MeasurePlan(val measure: Measure, val events: List<EventPlan>) {
    val springTotal: Float = events.sumOf { it.spring.toDouble() }.toFloat()
    val eventsWidth: Float = events.sumOf { it.naturalWidth.toDouble() }.toFloat()
    val isFullMeasureRest: Boolean =
        events.size == 1 && events[0].event is RestEvent && events[0].event.duration.value == NoteValue.WHOLE
}

/**
 * Works out the clef, key and time in effect at each measure. Only the top staff is laid out until Phase 2
 * (multi-staff layout), so its clef is the one tracked.
 */
internal fun resolveContexts(measures: List<Measure>): List<Context> {
    var clef = Clef.TREBLE
    var key = KeySignature.C_MAJOR
    var time = TimeSignature.FOUR_FOUR
    var clefSrc: Measure? = null
    var keySrc: Measure? = null
    var timeSrc: Measure? = null
    return measures.mapIndexed { i, m ->
        val first = i == 0
        val mClef = m.staves.first().clef
        val clefChanged = mClef != null && (first || mClef != clef)
        // A change of mode alone (D major to B minor) looks the same, so it isn't drawn.
        val keyChanged = m.key?.let { first || it.fifths != key.fifths } ?: false
        val timeChanged = first || (m.time != null && m.time != time)
        val previousKey = key
        mClef?.let {
            clef = it
            clefSrc = m
        }
        m.key?.let {
            key = it
            keySrc = m
        }
        m.time?.let {
            time = it
            timeSrc = m
        }
        Context(
            clef, key, time,
            clefSrc ?: m, keySrc ?: m, timeSrc ?: m,
            clefChanged, keyChanged, timeChanged,
            previousKey,
        )
    }
}

/** Measures everything about a measure that doesn't depend on where it lands on the page. */
internal object MeasurePlanner {

    fun plan(measure: Measure, ctx: Context): MeasurePlan {
        val accidentals = AccidentalState(ctx.key)
        // Phase 2 lays out every staff; for now, the top one.
        val events = measure.staves.first().events.map { event ->
            when (event) {
                is NoteEvent -> planNoteEvent(event, ctx.clef, accidentals)
                is RestEvent -> planRest(event)
            }
        }
        return MeasurePlan(measure, events)
    }

    private fun planNoteEvent(event: NoteEvent, clef: Clef, accidentals: AccidentalState): NoteEventPlan {
        val notes = event.notes.mapIndexed { i, n ->
            NotePlan(i, clef.staffStep(n.pitch), accidentals.accidentalFor(n.pitch))
        }
        val hasStem = event.duration.value != NoteValue.WHOLE
        val stemUp = NotationRules.stemUp(notes.map { it.staffStep })
        displaceSeconds(notes, headsUpward = stemUp || !hasStem)
        val accidentalColumns = assignAccidentalColumns(notes)

        val anyDisplaced = notes.any { it.displaced }
        val displacedLeft = anyDisplaced && hasStem && !stemUp
        val displacedRight = anyDisplaced && !displacedLeft
        val flag = if (hasStem) NotationRules.flagGlyph(event.duration.value, stemUp) else null
        val accidentalsWidth = if (accidentalColumns > 0) {
            accidentalColumns * Engraving.ACCIDENTAL_COLUMN_WIDTH + Engraving.ACCIDENTAL_GAP
        } else {
            0f
        }
        val left = accidentalsWidth + if (displacedLeft) Engraving.headWidth else 0f
        val right = Engraving.headWidth * (if (displacedRight) 2 else 1) +
            Engraving.dotsWidth(event.duration.dots) +
            (if (flag != null && stemUp) Bravura.metrics(flag).width else 0f) +
            Engraving.EVENT_RIGHT_CLEARANCE
        return NoteEventPlan(event, notes, stemUp, left, right, NotationRules.spacingFor(event.duration))
    }

    /**
     * Notes a second apart can't share a column, so every other one moves to the far side of the stem.
     * Works upward from the bottom note for up-stems, downward from the top note for down-stems.
     */
    private fun displaceSeconds(notes: List<NotePlan>, headsUpward: Boolean) {
        val ordered = if (headsUpward) notes.sortedBy { it.staffStep } else notes.sortedByDescending { it.staffStep }
        ordered.zipWithNext { previous, note ->
            if (!previous.displaced && abs(note.staffStep - previous.staffStep) == 1) note.displaced = true
        }
    }

    /** Stacks accidentals into columns so that ones too close vertically don't collide. Returns the column count. */
    private fun assignAccidentalColumns(notes: List<NotePlan>): Int {
        val columns = mutableListOf<MutableList<Int>>()
        for (n in notes.filter { it.accidental != null }.sortedByDescending { it.staffStep }) {
            val col = columns.indexOfFirst { c ->
                c.all { abs(it - n.staffStep) >= Engraving.ACCIDENTAL_CLEARANCE_STEPS }
            }
            if (col >= 0) {
                columns[col] += n.staffStep
                n.accidentalColumn = col
            } else {
                columns += mutableListOf(n.staffStep)
                n.accidentalColumn = columns.lastIndex
            }
        }
        return columns.size
    }

    private fun planRest(event: RestEvent): RestEventPlan {
        val glyph = NotationRules.restGlyph(event.duration.value)
        val right = Bravura.metrics(glyph).width + Engraving.dotsWidth(event.duration.dots) +
            Engraving.EVENT_RIGHT_CLEARANCE
        return RestEventPlan(event, right, NotationRules.spacingFor(event.duration))
    }
}
