package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score

/**
 * Where Add mode enters music: staff [staff] of part [part], [tick] ticks into measure [measure], at staff position
 * [step] (0 is the bottom line, 8 the top). The cursor is never inside a note: it's at a note's start, which
 * entering there moves along, anywhere in a rest, whose time entering takes, or at the end of the staff, which is the
 * end of its last measure, where entering adds measures.
 */
data class InputCursor(val part: Int, val staff: Int, val measure: Int, val tick: Int, val step: Int) {
    companion object {
        /** The top staff's first moment, on its middle line. */
        val START = InputCursor(0, 0, 0, 0, MIDDLE_LINE)

        /** Staff positions the cursor stays within: five ledger lines above and below the staff, and a little more. */
        val STEPS = -12..20
    }
}

/** The staff position of a staff's middle line. */
internal const val MIDDLE_LINE = 4

/** An event on the cursor's staff and measure, from [start] to [end] ticks into the measure. */
internal class Placed(val event: Event, val start: Int, val end: Int)

/** Moving the [InputCursor] through a score, and saying where it is. */
object Cursors {
    /** The cursor at [ref]'s event, on its note (or its chord's first), or on the middle line for a rest; or null. */
    fun at(score: Score, ref: ElementRef): InputCursor? {
        // A syllable's cursor is at the note it's sung to.
        val id = (ref as? ElementRef.NoteRef)?.eventId ?: (ref as? ElementRef.EventRef)?.eventId
            ?: (ref as? ElementRef.LyricRef)?.eventId ?: return null
        val at = score.staffLines().event(id) ?: return null
        val place = at.place
        val start = score.placedIn(place.part, place.staff, place.measure).first { it.event.id == id }.start
        val index = (ref as? ElementRef.NoteRef)?.noteIndex ?: 0
        val step = (at.event as? NoteEvent)?.notes?.getOrNull(index)?.pitch
            ?.let { score.clefAt(place.part, place.staff, place.measure).staffStep(it) } ?: MIDDLE_LINE
        return InputCursor(place.part, place.staff, place.measure, start, step)
    }

    /** [cursor] made valid in [score]: within its staves and measures, and moved to the start of a note it's inside. */
    fun valid(score: Score, cursor: InputCursor): InputCursor {
        val part = cursor.part.coerceIn(score.parts.indices)
        val staff = cursor.staff.coerceIn(0 until score.parts[part].staves)
        val last = score.parts[part].measures.lastIndex
        val measure = cursor.measure.coerceIn(0..last)
        val cap = score.capacity(part, measure, staff)
        val tick = cursor.tick.coerceIn(0..cap)
        val inside = score.placedIn(part, staff, measure).firstOrNull { tick in it.start + 1 until it.end }
        val snapped = if (inside?.event is NoteEvent) inside.start else tick
        return normalized(score, InputCursor(part, staff, measure, snapped, cursor.step.coerceIn(InputCursor.STEPS)))
    }

    /**
     * The next position along the staff: the end of a note, or [duration] further into a rest, but no further than
     * its end. Null at the end of the staff.
     */
    fun next(score: Score, cursor: InputCursor, duration: Duration): InputCursor? {
        val c = valid(score, cursor)
        val here =
            score.placedIn(c.part, c.staff, c.measure).firstOrNull { c.tick in it.start until it.end } ?: return null
        val tick = if (here.event is RestEvent) {
            minOf(
                c.tick + stepThrough(here.event, duration),
                here.end,
            )
        } else {
            here.end
        }
        return normalized(score, c.copy(tick = tick))
    }

    /**
     * The position before: the start of a note, or [duration] back in a rest, no further than its start. Null at the
     * start of the staff.
     */
    fun previous(score: Score, cursor: InputCursor, duration: Duration): InputCursor? {
        val c = valid(score, cursor)
        val (measure, tick) = score.endBefore(c) ?: return null
        val before = score.placedIn(c.part, c.staff, measure).firstOrNull { tick - 1 in it.start until it.end }
        val back = when {
            before == null -> 0
            before.event is RestEvent -> maxOf(tick - stepThrough(before.event, duration), before.start)
            else -> before.start
        }
        return c.copy(measure = measure, tick = back)
    }

    /** [steps] staff positions higher (or lower, if negative), within [InputCursor.STEPS]. */
    fun moved(cursor: InputCursor, steps: Int): InputCursor? =
        (cursor.step + steps).takeIf { it in InputCursor.STEPS }?.let { cursor.copy(step = it) }

    /**
     * The same moment on the staff [delta] staves down the score (up, if negative), on its middle line, so notes
     * entered there start in that staff's range rather than where the cursor was on the other; or null if there's
     * no such staff.
     */
    fun otherStaff(score: Score, cursor: InputCursor, delta: Int): InputCursor? {
        val staves = score.parts.flatMapIndexed { p, part -> (0 until part.staves).map { p to it } }
        val target = staves.getOrNull(staves.indexOf(cursor.part to cursor.staff) + delta) ?: return null
        return valid(score, cursor.copy(part = target.first, staff = target.second, step = MIDDLE_LINE))
    }

    /**
     * The pitch at the cursor: its staff position in the clef there, with the sharp or flat a note written there
     * without an accidental would have, from an earlier note at that position in the measure, or the key signature.
     */
    fun pitch(score: Score, cursor: InputCursor): Pitch {
        val natural = score.clefAt(cursor.part, cursor.staff, cursor.measure).pitchAt(cursor.step)
        return score.inEffect(cursor.part, cursor.staff, cursor.measure, cursor.tick, natural)
    }

    /**
     * Where the cursor is, in words: "F sharp 5, beat 3, measure 8, on a quarter rest". What's there says what
     * entering does: on a rest it takes the rest's time; on a note it goes before it, moving it along.
     */
    fun describe(score: Score, cursor: InputCursor): String {
        val c = valid(score, cursor)
        val part = score.parts[c.part]
        val measure = part.measures[c.measure]
        val time = score.timeAt(c.part, c.measure)
        val cap = score.capacity(c.part, c.measure, c.staff)
        val offset = if (measure.pickup) time.measureTicks - cap else 0
        val number = Descriptions.measureNumber(part, c.measure)
        val pitch = Descriptions.pitch(pitch(score, c))
        val here = score.placedIn(c.part, c.staff, c.measure).firstOrNull { c.tick in it.start until it.end }
            ?: return "$pitch, end of the staff, after measure $number"
        val what = when (val event = here.event) {
            is RestEvent -> {
                val rest = if (event.fullMeasure) {
                    "measure rest"
                } else {
                    "${Descriptions.durationValue(
                        event.duration,
                    )} rest"
                }
                if (here.start == c.tick) "on ${article(rest)}" else "in ${article(rest)}"
            }

            is NoteEvent -> "on " + if (event.notes.size == 1) {
                "${Descriptions.pitch(event.notes[0].pitch)}, ${Descriptions.durationValue(event.duration)} note"
            } else {
                "a chord"
            }
        }
        return "$pitch, ${Descriptions.beat(c.tick + offset, time)}, measure $number, $what"
    }

    /** The staff the cursor is on, as a heading for moving between staves: "Violin", or "Piano, lower staff". */
    fun staffName(score: Score, cursor: InputCursor): String {
        val part = score.parts[cursor.part]
        val name = part.name.ifBlank { "Part ${cursor.part + 1}" }
        return if (part.staves == 1) name else "$name, ${Descriptions.staff(cursor.staff, part.staves)}"
    }

    /** At the end of its measure, the cursor is at the start of the next, unless it's at the end of the staff. */
    private fun normalized(score: Score, c: InputCursor): InputCursor {
        val last = score.parts[c.part].measures.lastIndex
        val cap = score.capacity(c.part, c.measure, c.staff)
        return if (c.tick >= cap && c.measure < last) c.copy(measure = c.measure + 1, tick = 0) else c
    }

    /** [cursor] moved [ticks] further along its staff, across barlines, stopping at the end of the staff. */
    internal fun advanced(score: Score, cursor: InputCursor, ticks: Int): InputCursor {
        var measure = cursor.measure
        var tick = cursor.tick + ticks
        val last = score.parts[cursor.part].measures.lastIndex
        while (measure < last) {
            val cap = score.capacity(cursor.part, measure, cursor.staff)
            if (tick < cap) break
            tick -= cap
            measure++
        }
        return valid(score, cursor.copy(measure = measure, tick = tick))
    }
}

/** How far the cursor moves through [rest] at a time: [duration], fitted to the rest's tuplet if it's in one. */
internal fun stepThrough(rest: Event, duration: Duration): Int =
    rest.duration.tuplet?.played(duration.writtenTicks) ?: duration.ticks

/**
 * Where the music before [c] ends, as a measure and a tick in it: [c] itself, or the end of the measure before if
 * [c] is at a measure's start. Null at the start of the staff.
 */
internal fun Score.endBefore(c: InputCursor): Pair<Int, Int>? = when {
    c.tick > 0 -> c.measure to c.tick
    c.measure > 0 -> (c.measure - 1) to capacity(c.part, c.measure - 1, c.staff)
    else -> null
}

/** The events of staff [staff] of measure [measure] of part [part], each with where it starts and ends. */
internal fun Score.placedIn(part: Int, staff: Int, measure: Int): List<Placed> {
    val cap = capacity(part, measure, staff)
    var t = 0
    return parts[part].measures[measure].staves[staff].events.map { e ->
        val length = if (e is RestEvent && e.fullMeasure) cap else e.duration.ticks
        Placed(e, t, t + length).also { t += length }
    }
}

/**
 * [natural] as a note written at [tick] in measure [measure] without an accidental would sound: with the
 * accidental of an earlier note at its staff position in the measure, or else the key signature's.
 */
internal fun Score.inEffect(part: Int, staff: Int, measure: Int, tick: Int, natural: Pitch): Pitch {
    val earlier = placedIn(part, staff, measure)
        .filter { it.start < tick }
        .flatMap { (it.event as? NoteEvent)?.notes.orEmpty() }
        .lastOrNull { it.pitch.diatonicIndex == natural.diatonicIndex }
    val alter = earlier?.pitch?.alter ?: keyAt(part, measure).alterFor(natural.step)
    return natural.copy(alter = alter)
}

private fun article(word: String): String = if (word.first() in "aeiou") "an $word" else "a $word"
