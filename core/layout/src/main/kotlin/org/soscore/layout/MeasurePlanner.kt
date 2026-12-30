package org.soscore.layout

import kotlin.math.abs
import org.soscore.layout.smufl.Bravura
import org.soscore.model.AccidentalState
import org.soscore.model.BeamType
import org.soscore.model.Beaming
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.StemDirection
import org.soscore.model.Stems
import org.soscore.model.TimeSignature
import org.soscore.model.Tuplets

/** The clef, key and time in effect at a measure, and which of them the measure changes. */
internal data class Context(
    val clef: Clef,
    val key: KeySignature,
    val time: TimeSignature,
    /**
     * The IDs of the measures that last set each attribute, so reminder clefs and keys can be selected. IDs, not
     * the measures, so that editing the notes of a measure that sets the clef doesn't change every context after it.
     */
    val clefSource: ElementId,
    val keySource: ElementId,
    val timeSource: ElementId,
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

    /** Space it needs left and right of the note column, with anything under the staff, such as its words. */
    val roomLeft: Float get() = leftWidth
    val roomRight: Float get() = rightWidth
}

/** An event in a [Column]: the staff it's on, counted down the whole score from 0, and its plan. */
internal class ColumnEntry(val staff: Int, val plan: EventPlan)

/**
 * The events on every staff that start at the same moment ([start], in ticks from the start of the measure),
 * which line up vertically. [spring] is the natural spacing for the time until the next column on any staff.
 */
internal class Column(val start: Int, val entries: List<ColumnEntry>, val spring: Float, minRight: Float = 0f) {
    /** Space needed left of the note column, by the widest of its events. */
    val leftWidth: Float = entries.maxOfOrNull { it.plan.roomLeft } ?: 0f

    /** Space needed right of the note column, by the widest of its events. */
    val rightWidth: Float = maxOf(minRight, entries.maxOfOrNull { it.plan.roomRight } ?: 0f)

    val naturalWidth: Float get() = leftWidth + maxOf(spring, rightWidth)

    /**
     * Space right of the note column once the line is justified: the natural space plus this column's share of
     * the line's extra space (`spring * (stretch - 1)`). This matches how the stretch factor is worked out, so a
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
    /** Whether the note is beamed to its neighbours, so its stem reaches the beam and it has no flag. */
    val beamed: Boolean = false,
    /** Its grace notes, in order, and the room they take, leftmost of all. */
    val graces: List<GracePlan> = emptyList(),
    val graceWidth: Float = 0f,
) : EventPlan {
    val hasStem: Boolean get() = event.duration.value != NoteValue.WHOLE

    /** Displaced heads go left of the stem on down-stems, right of it otherwise. */
    val displacedLeft: Boolean get() = notes.any { it.displaced } && hasStem && !stemUp

    // Its words, below the staff, need room beside the notes' room rather than added to it.
    override val roomLeft: Float = maxOf(leftWidth, LyricMetrics.leftOf(event.lyrics))
    override val roomRight: Float = maxOf(rightWidth, LyricMetrics.rightOf(event.lyrics))
    val displacedRight: Boolean get() = notes.any { it.displaced } && !displacedLeft
}

/**
 * A beamed group on staff [staff] (counted down the whole score): its notes in order, their shared stem direction,
 * and each note's beams from the main beam out ([beams]).
 */
internal class BeamGroupPlan(
    val staff: Int,
    val events: List<NoteEventPlan>,
    val stemUp: Boolean,
    val beams: List<List<BeamType>>,
)

/**
 * A tuplet group on staff [staff] (counted down the whole score): its notes and rests in order, the number drawn
 * over it ([actual]), whether it has a bracket ([Tuplets.bracketed]), and whether it goes [above] the staff, on the
 * side most of its stems point to.
 */
internal class TupletPlan(
    val staff: Int,
    val events: List<EventPlan>,
    val actual: Int,
    val bracketed: Boolean,
    val above: Boolean,
)

internal class RestEventPlan(override val event: RestEvent, override val rightWidth: Float) : EventPlan {
    override val leftWidth: Float get() = 0f
}

/**
 * One measure across every staff: the [columns] of events that line up, and the staves that hold only a
 * whole rest ([measureRests]), which is centred in the measure instead of taking a column. [end] is the length of
 * the longest staff, in ticks.
 */
internal class MeasurePlan(
    val columns: List<Column>,
    val measureRests: Map<Int, RestEventPlan>,
    val end: Int,
    /** The beamed groups on every staff. */
    val beams: List<BeamGroupPlan> = emptyList(),
    /** The tuplet groups on every staff. */
    val tuplets: List<TupletPlan> = emptyList(),
) {
    val springTotal: Float = columns.sumOf { it.spring.toDouble() }.toFloat()
    val eventsWidth: Float = columns.sumOf { it.naturalWidth.toDouble() }.toFloat()
}

/**
 * One staff's part of a measure, for planning: the part's measure (null if the part has none this far), which of
 * its staves, the clef, key and time in effect there, and the pitches tied over into it from the measure before.
 */
internal class StaffInput(
    val measure: Measure?,
    val staffInPart: Int,
    val ctx: Context?,
    val tiedIn: Set<Pitch> = emptySet(),
)

/** Works out the clef, key and time in effect at each of a part's [measures], on staff [staff] of the part. */
internal fun resolveContexts(measures: List<Measure>, staff: Int = 0): List<Context> {
    var clef = Clef.TREBLE
    var key = KeySignature.C_MAJOR
    var time = TimeSignature.FOUR_FOUR
    var clefSrc: Measure? = null
    var keySrc: Measure? = null
    var timeSrc: Measure? = null
    return measures.mapIndexed { i, m ->
        val first = i == 0
        val mClef = m.staves.getOrNull(staff)?.clef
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
            (clefSrc ?: m).id, (keySrc ?: m).id, (timeSrc ?: m).id,
            clefChanged, keyChanged, timeChanged,
            previousKey,
        )
    }
}

/** Measures everything about a measure that doesn't depend on where it lands on the page. */
internal object MeasurePlanner {

    /**
     * Plans one measure on every staff of the score ([staves], top to bottom). Events starting at the same
     * moment on any staff share a column. Each column's spring is the natural spacing for the time until the
     * next column, or the end of the measure, so the staves line up and busier staves spread the others out.
     */
    fun plan(staves: List<StaffInput>): MeasurePlan {
        val starts = sortedMapOf<Int, MutableList<ColumnEntry>>()
        val measureRests = mutableMapOf<Int, RestEventPlan>()
        val beams = mutableListOf<BeamGroupPlan>()
        val tuplets = mutableListOf<TupletPlan>()
        var end = 0
        staves.forEachIndexed { staff, input ->
            val ctx = input.ctx ?: return@forEachIndexed
            val events = input.measure?.staves?.getOrNull(input.staffInPart)?.events ?: return@forEachIndexed
            // A staff holding only a whole rest has a measure rest, centred whatever the time signature.
            val only = events.singleOrNull()
            if (only is RestEvent && only.duration.value == NoteValue.WHOLE) {
                measureRests[staff] = planRest(only)
                end = maxOf(end, if (only.fullMeasure) fullMeasureTicks(staves, ctx) else only.duration.ticks)
                return@forEachIndexed
            }
            // Accidentals carry through the measure on their own staff only.
            val accidentals = AccidentalState(ctx.key)
            // A beamed group shares one stem direction, as Stems gives it, which the MusicXML writer saves too.
            val pickup = input.measure?.pickup == true
            val groups = Beaming.groups(events, ctx.time, pickup)
            val drawn = Stems.drawnUp(events, ctx.clef, ctx.time, pickup)
            val groupStemUp = groups.flatMap { group -> group.map { it to (drawn[it] == true) } }.toMap()
            var tiedIn = input.tiedIn
            var t = 0
            val plans = events.mapIndexed { i, event ->
                val plan = when (event) {
                    is NoteEvent -> planNoteEvent(event, ctx.clef, accidentals, tiedIn, groupStemUp[i])
                    is RestEvent -> planRest(event)
                }
                tiedIn = (event as? NoteEvent)?.tiedPitches().orEmpty()
                starts.getOrPut(t) { mutableListOf() } += ColumnEntry(staff, plan)
                t += event.duration.ticks
                plan
            }
            end = maxOf(end, t)
            for (group in groups) {
                val members = group.map { plans[it] as NoteEventPlan }
                beams += BeamGroupPlan(staff, members, members.first().stemUp, Beaming.beams(group.map { events[it] }))
            }
            tuplets += Tuplets.groups(events).map { range -> tupletPlan(staff, range, events, plans, groups) }
        }
        val times = starts.keys.toList()
        // Room after each column for the chord symbols above it, so the next doesn't meet it.
        val chords = chordRoom(staves, times.ifEmpty { listOf(0) })
        val columns = times.mapIndexed { i, start ->
            val next = times.getOrNull(i + 1) ?: maxOf(end, start)
            Column(start, starts.getValue(start), NotationRules.spacingFor(next - start), minRight = chords[i] ?: 0f)
        }.ifEmpty {
            // Only measure rests (or nothing): the measure is as wide as a whole note's spacing.
            val rest = measureRests.values.maxOfOrNull { it.rightWidth } ?: 0f
            val room = maxOf(rest, chords[0] ?: 0f)
            listOf(Column(0, emptyList(), NotationRules.spacingFor(Duration.WHOLE.ticks), minRight = room))
        }
        return MeasurePlan(columns, measureRests, end, beams, tuplets)
    }

    /** The tuplet group [range] of [events], whose plans are [plans], on a staff whose beamed groups are [beams]. */
    private fun tupletPlan(
        staff: Int,
        range: IntRange,
        events: List<Event>,
        plans: List<EventPlan>,
        beams: List<List<Int>>,
    ): TupletPlan {
        val members = range.map { plans[it] }
        val notes = members.filterIsInstance<NoteEventPlan>()
        val above = notes.count { it.stemUp } * 2 >= notes.size
        val tuplet = checkNotNull(events[range.first].duration.tuplet)
        return TupletPlan(staff, members, tuplet.actual, Tuplets.bracketed(range, beams), above)
    }

    /**
     * How long a full-measure rest lasts in the measure [staves] share: what the other staves hold, in a pickup,
     * else a full measure in [ctx]'s time. Its whole rest's duration is only how it's drawn.
     */
    private fun fullMeasureTicks(staves: List<StaffInput>, ctx: Context): Int {
        val written = staves.maxOfOrNull { input ->
            val events = input.measure?.staves?.getOrNull(input.staffInPart)?.events.orEmpty()
            events.sumOf { if (it is RestEvent && it.fullMeasure) 0 else it.duration.ticks }
        } ?: 0
        val pickup = staves.any { it.measure?.pickup == true }
        return if (pickup && written > 0) written else ctx.time.measureTicks
    }

    /** Which way [event]'s stem points: its beamed group's way, the way it's set, or the engraving rule's. */
    private fun stemUp(event: NoteEvent, notes: List<NotePlan>, beamStemUp: Boolean?): Boolean =
        beamStemUp ?: event.stem?.let { it == StemDirection.UP } ?: NotationRules.stemUp(notes.map { it.staffStep })

    private fun planNoteEvent(
        event: NoteEvent,
        clef: Clef,
        accidentals: AccidentalState,
        tiedIn: Set<Pitch>,
        /** The stem direction of the note's beamed group, or null if it isn't beamed. */
        beamStemUp: Boolean?,
    ): NoteEventPlan {
        // Grace notes come first, so their accidentals carry on to the note, as any accidental does.
        val graces = event.graces.map { g ->
            GracePlan(
                g,
                g.pitches.map { clef.staffStep(it) },
                g.pitches.map { accidentals.accidentalFor(it) },
            )
        }
        val graceWidth = GraceRoom.width(graces)
        val notes = event.notes.mapIndexed { i, n ->
            NotePlan(i, clef.staffStep(n.pitch), accidentals.accidentalFor(n.pitch, tiedOver = n.pitch in tiedIn))
        }
        val hasStem = event.duration.value != NoteValue.WHOLE
        val stemUp = stemUp(event, notes, beamStemUp)
        displaceSeconds(notes, headsUpward = stemUp || !hasStem)
        val accidentalColumns = assignAccidentalColumns(notes)

        val anyDisplaced = notes.any { it.displaced }
        val displacedLeft = anyDisplaced && hasStem && !stemUp
        val displacedRight = anyDisplaced && !displacedLeft
        val flag = if (hasStem && beamStemUp == null) NotationRules.flagGlyph(event.duration.value, stemUp) else null
        val accidentalsWidth = if (accidentalColumns > 0) {
            accidentalColumns * Engraving.ACCIDENTAL_COLUMN_WIDTH + Engraving.ACCIDENTAL_GAP
        } else {
            0f
        }
        val left = accidentalsWidth + (if (displacedLeft) Engraving.headWidth else 0f) +
            (if (event.arpeggio != null) Engraving.ARPEGGIO_WIDTH else 0f) + graceWidth
        val right = Engraving.headWidth * (if (displacedRight) 2 else 1) +
            Engraving.dotsWidth(event.duration.dots) +
            (if (flag != null && stemUp) Bravura.metrics(flag).width else 0f) +
            (if (event.glide != null) Engraving.GLIDE_ROOM else 0f) +
            Engraving.EVENT_RIGHT_CLEARANCE
        return NoteEventPlan(event, notes, stemUp, left, right, beamed = beamStemUp != null, graces, graceWidth)
    }

    /**
     * Notes a second apart can't share a column, so every other one moves to the far side of the stem.
     * Works upward from the bottom note for up-stems, downward from the top note for down-stems.
     */
    private fun displaceSeconds(notes: List<NotePlan>, headsUpward: Boolean) {
        displacedSeconds(notes.map { it.staffStep }, headsUpward).forEachIndexed { i, d -> notes[i].displaced = d }
    }

    /** Stacks accidentals into columns so that ones too close vertically don't collide. Returns the column count. */
    private fun assignAccidentalColumns(notes: List<NotePlan>): Int {
        val columns = accidentalColumns(notes.map { n -> n.staffStep.takeIf { n.accidental != null } })
        columns.forEachIndexed { i, c -> notes[i].accidentalColumn = c ?: 0 }
        return columnCount(columns)
    }

    private fun planRest(event: RestEvent): RestEventPlan {
        val glyph = NotationRules.restGlyph(event.duration.value)
        val right = Bravura.metrics(glyph).width + Engraving.dotsWidth(event.duration.dots) +
            Engraving.EVENT_RIGHT_CLEARANCE
        return RestEventPlan(event, right)
    }
}

/** The pitches of this event's notes that are tied to the next event. */
internal fun NoteEvent.tiedPitches(): Set<Pitch> = notes.filter { it.tiedToNext }.map { it.pitch }.toSet()
