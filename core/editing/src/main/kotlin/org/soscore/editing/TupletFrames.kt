package org.soscore.editing

import org.soscore.layout.TupletNames
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.TimeSignature
import org.soscore.model.Tuplet

/** An edit inside a tuplet that its rests haven't room for. */
internal class NoRoomInTuplet(tuplet: Tuplet) :
    UnwritableLength("There isn't room for that in the ${TupletNames.of(tuplet)}.")

/** A tuplet entered inside another, which SOScore doesn't support. */
internal class TupletInTuplet(tuplet: Tuplet) :
    UnwritableLength("That's in a ${TupletNames.of(tuplet)} already, and tuplets can't go inside one another yet.")

/**
 * Changes made inside one tuplet group, which keep it as long as it was. They work in its written lengths (a triplet
 * eighth is an eighth here), as if it were a measure of its [Tuplet.actual] units: a note made longer takes the
 * rests after it in the group, one made shorter leaves rests, and one entered on a rest takes its time. Rests are
 * written to show the group's beats, and everything in it stays in its tuplet.
 */
internal object TupletFrames {
    /** Something in a group being changed: an event, or silence to write as rests, [written] ticks long as written. */
    private class Slot(val event: Event?, val written: Int, val id: ElementId? = null) {
        /** Whether it's silence or a rest, whose time a longer note may take. */
        val silent: Boolean get() = event == null || event is RestEvent
    }

    /** [group] with its event [id] replaced by [event] (in the same tuplet), taking or leaving rests after it. */
    fun withLength(group: List<Event>, id: ElementId, event: Event, ids: IdSource): List<Event> {
        val tuplet = tupletOf(group)
        val slots = group.map { Slot(it, it.duration.writtenTicks) }.toMutableList()
        val i = slots.indexOfFirst { it.event?.id == id }
        val owed = event.duration.writtenTicks - slots[i].written
        slots[i] = Slot(event, event.duration.writtenTicks)
        return written(owing(slots, i, owed, tuplet), tuplet, ids)
    }

    /**
     * [group] with [event] entered [offset] ticks into it, as played: on a rest, taking its time from there; on a
     * note, in its place, as moving the group's notes along within it would leave no room. Either way it takes the
     * rests after it if it needs more time, or leaves rests if it needs less.
     */
    fun withEntry(group: List<Event>, offset: Int, event: Event, ids: IdSource): List<Event> {
        val tuplet = tupletOf(group)
        val at = writtenOffset(tuplet, offset)
        val slots = group.map { Slot(it, it.duration.writtenTicks) }.toMutableList()
        var start = 0
        var i = 0
        while (i < slots.size && start + slots[i].written <= at) start += slots[i++].written
        val here = slots.getOrNull(i)?.event ?: throw NoRoomInTuplet(tuplet)
        val before = at - start
        if (here !is RestEvent && before > 0) throw NoRoomInTuplet(tuplet)
        val written = event.duration.writtenTicks
        slots.removeAt(i)
        if (before > 0) slots.add(i++, Slot(null, before, here.id))
        slots.add(i, Slot(event, written))
        val owed = written - (here.duration.writtenTicks - before)
        return written(owing(slots, i, owed, tuplet), tuplet, ids)
    }

    /** How far into a group of [tuplet] [played] ticks are, as written. */
    fun writtenOffset(tuplet: Tuplet, played: Int): Int = played * tuplet.actual / tuplet.normal

    /** A group of [tuplet] holding [first] as its first [Tuplet.unit], then rests, a unit each, to fill it. */
    fun made(tuplet: Tuplet, first: Event, ids: IdSource): List<Event> {
        val unit = Duration(tuplet.unit, tuplet = tuplet)
        val rests = List(tuplet.actual - 1) { RestEvent(ids.next(), unit) }
        return listOf(first) + rests
    }

    /** [slots] with [owed] written ticks taken from the rests after [i], or given up as silence after it. */
    private fun owing(slots: MutableList<Slot>, i: Int, owed: Int, tuplet: Tuplet): List<Slot> {
        var left = owed
        if (left < 0) slots.add(i + 1, Slot(null, -left))
        while (left > 0 && slots.getOrNull(i + 1)?.silent == true) {
            val taken = slots.removeAt(i + 1)
            if (taken.written > left) slots.add(i + 1, Slot(null, taken.written - left, taken.id ?: taken.event?.id))
            left -= taken.written
        }
        if (left > 0) throw NoRoomInTuplet(tuplet)
        return slots
    }

    /** The events [slots] are, in [tuplet]: events as they are, silence written as rests that show its beats. */
    private fun written(slots: List<Slot>, tuplet: Tuplet, ids: IdSource): List<Event> {
        val time = TimeSignature(tuplet.actual, NoteValue.WHOLE.ticks / tuplet.unit.ticks)
        val out = mutableListOf<Event>()
        var pos = 0
        var gapStart = -1
        var gapId: ElementId? = null
        fun flush() {
            if (gapStart < 0) return
            val rests = Lengths.rests(gapStart, pos, time) ?: throw NoRoomInTuplet(tuplet)
            rests.forEachIndexed { k, d ->
                val duration = runCatching { d.copy(tuplet = tuplet) }.getOrNull() ?: throw NoRoomInTuplet(tuplet)
                out += RestEvent(gapId.takeIf { k == 0 } ?: ids.next(), duration)
            }
            gapStart = -1
            gapId = null
        }
        for (slot in slots) {
            val event = slot.event
            if (event == null) {
                if (gapStart < 0) {
                    gapStart = pos
                    gapId = slot.id
                }
            } else {
                flush()
                out += event
            }
            pos += slot.written
        }
        flush()
        return out
    }

    private fun tupletOf(group: List<Event>): Tuplet = checkNotNull(group.first().duration.tuplet)
}
