package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.TupletNames
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Tuplet
import org.soscore.model.Tuplets

/**
 * Making and removing tuplets, as MuseScore does: a tuplet takes the length of what it's made from, so a quarter
 * made a triplet becomes three triplet eighths in a quarter's time, the first keeping the note's pitch and the others
 * rests, ready to enter notes into. Triplets, quintuplets and sextuplets divide a plain length (3, 5 and 6 in the time
 * of 2, 4 and 4); duplets and quadruplets a dotted one (2 and 4 in the time of 3).
 */
object TupletEdits {
    /** The tuplets that can be made, by their number of notes, each on the Control key with that number. */
    val SIZES = listOf(2, 3, 4, 5, 6)

    /**
     * What `Ctrl` with [actual] does in Edit mode: makes the selected note or rest a tuplet of [actual] notes, or, if
     * it's in one of [actual] already, removes it.
     */
    fun toggle(actual: Int): Edit = ToggleTuplet(actual)

    /**
     * What `Ctrl` with [actual] does to [selection]: removes the tuplet of [actual] it's in, or makes it one, each
     * named for what it does, so undo says which.
     */
    fun toggle(actual: Int, score: Score, selection: Set<ElementRef>): Edit {
        val tuplet = selectedEvents(score.staffLines(), selection).singleOrNull()?.event?.duration?.tuplet
        return if (tuplet?.actual == actual) remove(tuplet) else toggle(actual)
    }

    /**
     * Removes the tuplet the selected note or rest is in, or makes it a triplet if it's in none: the palette's
     * button.
     */
    fun tripletOrRemove(score: Score, selection: Set<ElementRef>): Edit {
        val tuplet = selectedEvents(score.staffLines(), selection).singleOrNull()?.event?.duration?.tuplet
        return tuplet?.let(::remove) ?: toggle(TRIPLET)
    }

    /** Removes the tuplet the selected note or rest is in: it becomes its first note or rest, as long as the whole. */
    private fun remove(tuplet: Tuplet): Edit = RemoveTuplet("Remove ${TupletNames.of(tuplet)}")

    /**
     * Enters a tuplet of [actual] rests at [cursor], in the time of [span], in Add mode, for notes to be entered into:
     * on a rest, taking its time, or before a note, moving the music along. The cursor stays at its start.
     */
    fun enter(cursor: InputCursor, span: Duration, actual: Int): Edit = EnterTuplet(cursor, span, actual)

    /**
     * The tuplet of [actual] notes in the time of [span], or null if there's none: [span] has the wrong number of dots
     * for it, or its notes would be shorter than a thirty-second.
     */
    fun tupletFor(span: Duration, actual: Int): Tuplet? {
        if (span.tuplet != null) return null
        val normal = when {
            span.dots == 0 && actual == TRIPLET -> 2
            span.dots == 0 && (actual == QUINTUPLET || actual == SEXTUPLET) -> FOUR
            span.dots == 1 && (actual == DUPLET || actual == FOUR) -> TRIPLET
            else -> return null
        }
        val unit = NoteValue.entries.firstOrNull { it.ticks * normal == span.ticks } ?: return null
        val tuplet = Tuplet(actual, normal, unit)
        return tuplet.takeIf { runCatching { Duration(unit, tuplet = it) }.isSuccess }
    }

    /** Why there's no tuplet of [actual] notes in the time of [span], in words. */
    fun whyNot(span: Duration, actual: Int): String {
        val name = TupletNames.of(Tuplet(actual, 1, NoteValue.QUARTER))
        val length = Descriptions.durationValue(span).let { if (it.first() in "aeiou") "an $it" else "a $it" }
        return when {
            span.tuplet != null -> "It's in a ${TupletNames.of(span.tuplet!!)} already."

            span.dots == 2 -> "A $name can't divide a double-dotted note."

            span.dots == 0 && (actual == DUPLET || actual == FOUR) ->
                "A $name divides a dotted note. For $length, use a triplet, Control 3, a quintuplet, Control 5, " +
                    "or a sextuplet, Control 6."

            span.dots == 1 && actual !in setOf(DUPLET, FOUR) ->
                "A $name divides a note without a dot. For $length, use a duplet, Control 2, or a quadruplet, " +
                    "Control 4."

            else -> "A $name of $length would need notes shorter than a thirty-second, which SOScore doesn't have."
        }
    }

    /** What the edit that makes [actual] does, as a name: "Make triplet". */
    fun makeName(actual: Int): String = "Make ${TupletNames.of(Tuplet(actual, 1, NoteValue.QUARTER))}"

    /** The tuplet edits that can be offered for [selection], as accessibility actions. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val event = selectedEvents(score.staffLines(), selection).singleOrNull()?.event
        val tuplet = event?.duration?.tuplet
        return when {
            event == null || (event is RestEvent && event.fullMeasure) -> emptyList()
            tuplet != null -> listOf(remove(tuplet))
            else -> SIZES.filter { tupletFor(event.duration, it) != null }.map(::toggle)
        }
    }

    private const val DUPLET = 2
    const val TRIPLET = 3
    private const val FOUR = 4
    private const val QUINTUPLET = 5
    private const val SEXTUPLET = 6
}

/** A tuplet's [tuplet] in words for what was done: "a triplet of eighths". */
private fun of(tuplet: Tuplet): String {
    val unit = Descriptions.durationValue(Duration(tuplet.unit))
    return "a ${TupletNames.of(tuplet)} of ${unit}s"
}

private class ToggleTuplet(private val actual: Int) : Edit {
    override val name = TupletEdits.makeName(actual)

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val at = selectedEvents(score.staffLines(), selection).singleOrNull()
            ?: return EditResult.Refused("Select one note or rest first.")
        val old = at.event
        val inTuplet = old.duration.tuplet
        if (inTuplet != null) {
            return if (inTuplet.actual == actual) {
                RemoveTuplet().apply(score, selection, ids)
            } else {
                EditResult.Refused(
                    "It's in a ${TupletNames.of(
                        inTuplet,
                    )} already. Remove that first, with Control ${inTuplet.actual}.",
                )
            }
        }
        val place = at.place
        val span = if (old is RestEvent && old.fullMeasure) {
            Lengths.single(score.capacity(place.part, place.measure, place.staff))
                ?: return EditResult.Refused("Make the measure rest a single length first.")
        } else {
            old.duration
        }
        val tuplet = TupletEdits.tupletFor(span, actual)
            ?: return EditResult.Refused(TupletEdits.whyNot(span, actual))
        val unit = Duration(tuplet.unit, tuplet = tuplet)
        val first: Event = when (old) {
            is NoteEvent -> old.copy(notes = old.notes.map { it.copy(tiedToNext = false) }, duration = unit)
            is RestEvent -> RestEvent(old.id, unit)
        }
        val group = TupletFrames.made(tuplet, first, ids)
        val result = try {
            score.changed(place.part, place.staff, place.measure, ids) { pieces ->
                val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == old.id }
                pieces[i] = Bundle(group)
                Change(i, 0)
            }
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        return EditResult.Done(result.score, selection, "Made ${of(tuplet)}")
    }
}

private class RemoveTuplet(override val name: String = "Remove tuplet") : Edit {
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val at = selectedEvents(score.staffLines(), selection).singleOrNull()
            ?: return EditResult.Refused("Select one note or rest first.")
        val tuplet = at.event.duration.tuplet ?: return EditResult.Refused("It isn't in a tuplet.")
        val place = at.place
        val events = score.parts[place.part].measures[place.measure].staves[place.staff].events
        val index = events.indexOfFirst { it.id == at.event.id }
        val group = events.slice(Tuplets.groups(events).first { index in it })
        val span = Lengths.single(group.sumOf { it.duration.ticks })
            ?: return EditResult.Refused(UnwritableLength().message.orEmpty())
        val first: Event = when (val e = group.first()) {
            is NoteEvent -> e.copy(notes = e.notes.map { it.copy(tiedToNext = false) }, duration = span)
            is RestEvent -> RestEvent(e.id, span)
        }
        val result = try {
            score.changed(place.part, place.staff, place.measure, ids) { pieces ->
                val i = pieces.indexOfFirst { p -> p is Bundle && p.events.first().id == first.id }
                pieces[i] = Fixed(first)
                Change(i, 0)
            }
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val selected = if (first is NoteEvent) ElementRef.NoteRef(first.id, 0) else ElementRef.EventRef(first.id)
        val kind = if (first is NoteEvent) "note" else "rest"
        val became = "${Descriptions.durationValue(span)} $kind"
        return EditResult.Done(
            result.score,
            setOf(selected),
            "Removed the ${TupletNames.of(tuplet)}. It's one $became now",
        )
    }
}

private class EnterTuplet(private val cursor: InputCursor, private val span: Duration, private val actual: Int) : Edit {
    override val name = TupletEdits.makeName(actual)

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val c = Cursors.valid(score, cursor)
        val tuplet = TupletEdits.tupletFor(span.plain, actual)
            ?: return EditResult.Refused(TupletEdits.whyNot(span.plain, actual))
        val group = TupletFrames.made(tuplet, RestEvent(ids.next(), Duration(tuplet.unit, tuplet = tuplet)), ids)
        val result = try {
            score.withEntry(c, Bundle(group), ids)
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val first = ElementRef.EventRef(group.first().id)
        val done = "Entered ${of(tuplet)}${consequences(result, group.first().id)}"
        return EditResult.Done(result.score, setOf(first), done, Cursors.valid(result.score, c))
    }
}
