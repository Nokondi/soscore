package org.soscore.editing

import org.soscore.editing.ArticulationEdits.onFirst
import org.soscore.editing.ArticulationEdits.onLast
import org.soscore.layout.TupletNames
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.StaffMeasure
import org.soscore.model.TimeSignature
import org.soscore.model.Tuplet
import org.soscore.model.Tuplets

/** Some of one staff's music, in time order, as it's poured back into measures: an event, or silence. */
internal sealed interface Piece {
    val ticks: Int
}

/**
 * An event, kept as it is where it fits in a measure. One that crosses a barline is split, a note into notes tied
 * over it; a note whose length isn't one duration is written as notes tied together.
 */
internal class Fixed(val event: Event, override val ticks: Int = event.duration.ticks) : Piece

/** Silence, written as rests that show the beats where it lands. Its first rest takes [id], if there is one. */
internal class Gap(override val ticks: Int, val id: ElementId? = null) : Piece

/** A tuplet group's [events], kept whole: moved along with the music, never split. */
internal class Bundle(val events: List<Event>) : Piece {
    override val ticks: Int = events.sumOf { it.duration.ticks }

    /** The tuplet its events are in. */
    val tuplet: Tuplet get() = checkNotNull(events.first().duration.tuplet)
}

/** Whether a piece holds a note or chord. */
internal val Piece.hasNotes: Boolean get() = !isRest

/** Whether a piece is silence: a gap, a rest, or a tuplet of rests alone, which an entered note may take. */
internal val Piece.isRest: Boolean get() = when (this) {
    is Gap -> true
    is Fixed -> event is RestEvent
    is Bundle -> events.all { it is RestEvent }
}

/** A length that can't be written with soscore's note values: only imported double dots leave one. */
internal open class UnwritableLength(
    message: String = "That length can't be written with the note values SOScore has.",
) : Exception(message)

/** Music moving along would put a tuplet across a barline, which it can't cross. */
internal class TupletAcrossBarline(tuplet: Tuplet) :
    UnwritableLength("That would put a ${TupletNames.of(tuplet)} across a barline, and it has to stay in its measure.")

/** What [rebalanced] did: the new score, how far later music moved along, the measures added, events split. */
internal class Rebalanced(val score: Score, val moved: Int, val added: Int, val split: Set<ElementId>)

/** The music of staff [staff] of part [part], from measure [from] up to [until], as pieces as long as they last. */
internal fun Score.pieces(part: Int, staff: Int, from: Int, until: Int = parts[part].measures.size): List<Piece> {
    val measures = parts[part].measures
    return (from until until).flatMap { m ->
        val events = measures[m].staves[staff].events
        val groups = Tuplets.groups(events).associateBy { it.first }
        val out = mutableListOf<Piece>()
        var i = 0
        while (i < events.size) {
            val group = groups[i]
            if (group != null) {
                out += Bundle(events.slice(group))
                i = group.last + 1
            } else {
                out += Fixed(events[i], lengthOf(events[i], part, m, staff))
                i++
            }
        }
        out
    }
}

/** How long [event] lasts in measure [measure]: a measure rest lasts the measure. */
internal fun Score.lengthOf(event: Event, part: Int, measure: Int, staff: Int): Int =
    if (event is RestEvent && event.fullMeasure) capacity(part, measure, staff) else event.duration.ticks

/**
 * This score with staff [staff] of part [part] holding [pieces] from measure [from] up to [until], by default the
 * end. If [until] is before the end, [pieces] must fill those measures exactly. Measures keep their
 * lengths: a pickup stays a pickup, and an imported measure that's too short or too long stays so. Music that no
 * longer fits moves along into the measures after, and the rests at the very end make room for it before new
 * measures are added, with rests in every other staff. Measures that come out the same stay the same objects.
 *
 * @throws UnwritableLength if some of the music can't be written with soscore's note values.
 */
internal fun Score.rebalanced(
    part: Int,
    staff: Int,
    from: Int,
    pieces: List<Piece>,
    ids: IdSource,
    until: Int = parts[part].measures.size,
): Rebalanced {
    val measures = parts[part].measures
    val caps = (from until until).map { capacity(part, it, staff) }
    require(until == measures.size || pieces.sumOf { it.ticks } == caps.sum()) { "the pieces must fill the measures" }
    val pour = Pour(ids)
    val queue = ArrayDeque(trimmed(pieces, caps.sum()))
    val poured = caps.mapIndexed { i, cap ->
        val m = from + i
        val time = timeAt(part, m)
        pour.measure(queue, cap, time, offset = if (measures[m].pickup) time.measureTicks - cap else 0)
    }
    val lastTime = timeAt(part, measures.lastIndex)
    val extra = buildList { while (queue.isNotEmpty()) add(pour.measure(queue, lastTime.measureTicks, lastTime, 0)) }

    val newParts = parts.mapIndexed { p, original ->
        val edited = if (p != part) {
            original
        } else {
            original.copy(
                measures = measures.mapIndexed { m, measure ->
                    val events = poured.getOrNull(m - from)
                    if (events == null || events == measure.staves[staff].events) {
                        measure
                    } else {
                        measure.withEvents(events, staff)
                    }
                },
            )
        }
        val grown = edited.withMeasuresAdded(extra.size, ids)
        if (p == part) grown.withStaffEvents(measures.size, staff, extra) else grown
    }
    val moved = (pieces.sumOf { it.ticks } - caps.sum()).coerceAtLeast(0)
    return Rebalanced(copy(parts = newParts), moved, extra.size, pour.split)
}

/** What a change to some music did: the piece at [index] takes [owed] ticks more than before (less if negative). */
internal class Change(val index: Int, val owed: Int)

/**
 * This score with [change] made to the music of staff [staff] of part [part], given as pieces from measure [measure]
 * on. Time the change owes is taken from the rests straight after the changed piece, across barlines too; if there
 * aren't enough, all the music after it moves along. Time it gives up is left as rests after it. Only the measures
 * that change are rebalanced: the first, or up to the last rest taken, unless the music moves along to the end.
 * [change] may be called more than once, each time with fresh pieces reaching further.
 */
internal fun Score.changed(
    part: Int,
    staff: Int,
    measure: Int,
    ids: IdSource,
    change: (MutableList<Piece>) -> Change,
): Rebalanced {
    val size = parts[part].measures.size
    var until = measure + 1
    fun take() = taking(pieces(part, staff, measure, until).toMutableList(), change)
    var taken = take()
    // It took every rest up to the barline and wants more: the next measure may start with rests too.
    while (taken.left > 0 && taken.ranOut && until < size) {
        until++
        taken = take()
    }
    if (taken.left > 0 && until < size) {
        until = size
        taken = take()
    }
    return rebalanced(part, staff, measure, taken.pieces, ids, until)
}

/** Pieces as [taking] leaves them, with [left] ticks still owed, and whether every rest after the change was taken. */
private class Taken(val pieces: List<Piece>, val left: Int, val ranOut: Boolean)

/** [pieces] with [change] made, then the time it owes taken from the rests after it, or the time it gave up left. */
private fun taking(pieces: MutableList<Piece>, change: (MutableList<Piece>) -> Change): Taken {
    val (i, owed) = change(pieces).let { it.index to it.owed }
    var delta = owed
    if (delta < 0) pieces.add(i + 1, Gap(-delta))
    while (delta > 0 && i + 1 < pieces.size && pieces[i + 1].isRest) {
        val rest = pieces.removeAt(i + 1)
        if (rest.ticks > delta) pieces.add(i + 1, Gap(rest.ticks - delta, rest.restId))
        delta -= rest.ticks
    }
    return Taken(pieces, delta.coerceAtLeast(0), ranOut = i + 1 >= pieces.size)
}

/** The ID a rest piece passes on to the rests it's written as. */
internal val Piece.restId: ElementId? get() = when (this) {
    is Gap -> id
    is Fixed -> event.id
    is Bundle -> events.first().id
}

/** [pieces] with rests taken off the end until they fit in [room], if they're longer: the end's silence gives way. */
private fun trimmed(pieces: List<Piece>, room: Int): List<Piece> {
    var excess = pieces.sumOf { it.ticks } - room
    if (excess <= 0) return pieces
    val out = pieces.toMutableList()
    while (excess > 0 && out.isNotEmpty() && out.last().isRest) {
        val last = out.removeAt(out.lastIndex)
        if (last.ticks > excess) out += Gap(last.ticks - excess, last.restId)
        excess -= last.ticks
    }
    return out
}

/**
 * This part with [count] measures added at the end, each a measure rest on every staff. The last takes over a final
 * barline.
 */
internal fun Part.withMeasuresAdded(count: Int, ids: IdSource): Part {
    if (count == 0) return this
    val last = measures.last()
    val final = last.endBarline == Barline.FINAL
    val added = List(count) { i ->
        Measure(
            ids.next(),
            List(staves) { StaffMeasure(listOf(RestEvent(ids.next(), Duration.WHOLE, fullMeasure = true))) },
            endBarline = if (final && i == count - 1) Barline.FINAL else Barline.REGULAR,
        )
    }
    val before = if (final) last.copy(endBarline = Barline.REGULAR) else last
    return copy(measures = measures.dropLast(1) + before + added)
}

/** This part with staff [staff] of the measures from [start] on holding [events], one list per measure. */
private fun Part.withStaffEvents(start: Int, staff: Int, events: List<List<Event>>): Part = copy(
    measures = measures.mapIndexed { m, measure ->
        events.getOrNull(m - start)?.let { measure.withEvents(it, staff) } ?: measure
    },
)

/** Pours pieces into measures one at a time, taking new IDs from [ids], and notes which events it split. */
internal class Pour(private val ids: IdSource) {
    val split = mutableSetOf<ElementId>()

    /**
     * Takes from [queue] the music for a measure [cap] ticks long in [time], whose beats are counted from [offset]
     * ticks before its start (a pickup's), splitting what crosses its end and leaving the rest in [queue].
     */
    fun measure(queue: ArrayDeque<Piece>, cap: Int, time: TimeSignature, offset: Int): List<Event> {
        val out = mutableListOf<Event>()
        var pos = 0
        var gapStart = -1
        var gapId: ElementId? = null
        fun flushGap() {
            if (gapStart < 0) return
            out +=
                rests(
                    gapStart,
                    pos,
                    cap,
                    time,
                    offset,
                    gapId,
                    wholeMeasure =
                        gapStart == 0 && pos == cap && out.isEmpty(),
                )
            gapStart = -1
            gapId = null
        }
        while (pos < cap && queue.isNotEmpty()) {
            var piece = queue.removeFirst()
            if (piece is Bundle && piece.ticks > cap - pos) throw TupletAcrossBarline(piece.tuplet)
            if (piece.ticks > cap - pos) {
                val (head, tail) = split(piece, cap - pos)
                queue.addFirst(tail)
                piece = head
            }
            val placed = placed(piece, pos, cap)
            if (placed == null) {
                if (gapStart < 0) {
                    gapStart = pos
                    gapId = piece.restId
                }
            } else {
                flushGap()
                out += placed
            }
            pos += piece.ticks
        }
        if (pos < cap && gapStart < 0) gapStart = pos
        pos = cap
        flushGap()
        return out
    }

    /** [piece] as the events it's written as at [pos] in a measure [cap] long, or null if it's silence to fill. */
    private fun placed(piece: Piece, pos: Int, cap: Int): List<Event>? {
        if (piece is Bundle) return piece.events
        if (piece !is Fixed) return null
        val event = piece.event
        return when {
            event is RestEvent && event.fullMeasure -> if (pos == 0 && piece.ticks == cap) listOf(event) else null
            event.duration.ticks == piece.ticks -> listOf(event)
            event is RestEvent -> null
            else -> tiedNotes(event as NoteEvent, piece.ticks)
        }
    }

    /** [event] written [ticks] long as notes tied together, the first keeping its ID, the last its ties. */
    private fun tiedNotes(event: NoteEvent, ticks: Int): List<Event> {
        val durations = Lengths.tied(ticks) ?: throw UnwritableLength()
        return durations.mapIndexed { i, d ->
            val last = i == durations.lastIndex
            event.copy(
                id = if (i == 0) event.id else ids.next(),
                notes = if (last) event.notes else event.notes.map { it.copy(tiedToNext = true) },
                duration = d,
                // Its slur starts on the first; an accent marks the first, a staccato or fermata the last; it's
                // rolled where it's struck, on the first, and glides on from the last. Its graces and words go
                // before and under the first.
                slurTo = event.slurTo.takeIf { i == 0 },
                articulations = marksOf(event, first = i == 0, last = last),
                arpeggio = event.arpeggio.takeIf { i == 0 },
                glide = event.glide.takeIf { last },
                graces = if (i == 0) event.graces else emptyList(),
                lyrics = if (i == 0) event.lyrics else emptyList(),
                extenderEnds = if (last) event.extenderEnds else emptySet(),
            )
        }
    }

    /** [piece] split [at] ticks in: a note into two tied notes, silence into two silences. */
    private fun split(piece: Piece, at: Int): Pair<Piece, Piece> {
        val event = (piece as? Fixed)?.event
        if (event !is NoteEvent) {
            val id = (piece as? Gap)?.id ?: event?.id
            return Gap(at, id) to Gap(piece.ticks - at)
        }
        split += event.id
        val head = event.copy(
            notes = event.notes.map { it.copy(tiedToNext = true) },
            articulations = marksOf(event, first = true, last = false),
            glide = null,
            extenderEnds = emptySet(),
        )
        val tail = event.copy(
            id = ids.next(),
            slurTo = null,
            articulations = marksOf(event, first = false, last = true),
            arpeggio = null,
            graces = emptyList(),
            lyrics = emptyList(),
        )
        return Fixed(head, at) to Fixed(tail, piece.ticks - at)
    }

    /** The articulations a part of [event], split into tied notes, keeps: the [first] part's, the [last]'s, or both. */
    private fun marksOf(event: NoteEvent, first: Boolean, last: Boolean): Set<Articulation> =
        (if (first) event.articulations.onFirst() else emptySet()) +
            (if (last) event.articulations.onLast() else emptySet())

    /** Rests from [start] to [end] of a measure: one measure rest if they fill a whole measure on their own. */
    private fun rests(
        start: Int,
        end: Int,
        cap: Int,
        time: TimeSignature,
        offset: Int,
        id: ElementId?,
        wholeMeasure: Boolean,
    ): List<Event> {
        if (wholeMeasure && offset == 0 && cap == time.measureTicks) {
            return listOf(RestEvent(id ?: ids.next(), Duration.WHOLE, fullMeasure = true))
        }
        val durations = Lengths.rests(start + offset, end + offset, time) ?: throw UnwritableLength()
        return durations.mapIndexed { i, d -> RestEvent(if (i == 0 && id != null) id else ids.next(), d) }
    }
}
