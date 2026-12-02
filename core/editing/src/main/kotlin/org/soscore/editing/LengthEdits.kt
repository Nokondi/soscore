package org.soscore.editing

import kotlin.math.abs
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Step

/**
 * Edits that change how long the selected notes and rests are, or turn one into the other.
 *
 * A note or rest made longer first takes the time of the rests straight after it, across barlines too; only if
 * there aren't enough do the notes after it move along, through the rest of the staff, with measures added at the
 * end if the music runs out of room. One made shorter leaves rests after it that show the beats. A note that ends
 * up crossing a barline is split into notes tied over it. Each staff, including each of a grand staff, changes on
 * its own.
 */
object LengthEdits {
    /** Makes the selected notes and rests [value]s, without a dot. */
    fun value(value: NoteValue): Edit = LengthEdit("Change length to ${Descriptions.durationValue(Duration(value))}") {
        Duration(value)
    }

    /** Doubles the selected notes' and rests' length: an eighth becomes a quarter, keeping any dot. */
    val longer: Edit = LengthEdit("Make longer", { "${name(it)} is as long as notes go." }) { d ->
        NoteValue.entries.getOrNull(d.value.ordinal - 1)?.let { runCatching { Duration(it, d.dots) }.getOrNull() }
    }

    /** Halves the selected notes' and rests' length: a quarter becomes an eighth, keeping any dot. */
    val shorter: Edit = LengthEdit("Make shorter", { "${name(it)} is as short as notes go." }) { d ->
        NoteValue.entries.getOrNull(d.value.ordinal + 1)?.let { runCatching { Duration(it, d.dots) }.getOrNull() }
    }

    val addDot: Edit = LengthEdit("Add dot") { it.copy(dots = 1) }
    val removeDot: Edit = LengthEdit("Remove dot") { it.copy(dots = 0) }

    /** Removes the dot from the selected notes if they all have one, else adds one: what the dot key does. */
    fun dotOrUndot(score: Score, selection: Set<ElementRef>): Edit {
        val events = selectedEvents(score.staffLines(), selection)
        return if (events.isNotEmpty() && events.all { it.event.duration.dots > 0 }) removeDot else addDot
    }

    /** What key 1 picks in other notation programs, a sixty-fourth note: soscore has none yet, and says so. */
    val sixtyFourth: Edit = object : Edit {
        override val name = "Change length to sixty-fourth"

        override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource) =
            EditResult.Refused("Sixty-fourth notes aren't available yet. The shortest is a thirty-second, key 2.")
    }

    /** Turns the selected notes into rests of the same length. */
    val toRest: Edit = ToRest

    /** Takes the selected note out of its chord, leaving the chord's other notes. */
    val removeFromChord: Edit = RemoveFromChord

    /** What the delete key does: takes a selected note of a chord out of it, or turns notes into rests. */
    fun deletion(score: Score, selection: Set<ElementRef>): Edit {
        val ref = selection.singleOrNull() as? ElementRef.NoteRef
        val chord = ref?.let { score.staffLines().note(it.eventId, it.noteIndex) }?.event?.notes?.size ?: 0
        return if (chord > 1) removeFromChord else toRest
    }

    /**
     * Turns the selected rests into notes: at [step] in the octave nearest the note before, or, with no [step], at
     * the note before's pitch, or the staff's middle line if there's none before it. The key signature gives the
     * sharp or flat.
     */
    fun toNote(step: Step? = null): Edit = ToNote(step)

    /** The edits that can be offered for [selection], as accessibility actions. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val events = selectedEvents(score.staffLines(), selection)
        if (events.isEmpty()) return emptyList()
        val lengths = listOf(longer, shorter, dotOrUndot(score, selection))
        return if (events.all { it.event is RestEvent }) lengths + toNote() else lengths + deletion(score, selection)
    }

    internal const val SELECT_A_NOTE_OR_REST = "Select a note or rest first."
}

/** "A whole note", "A dotted quarter rest". */
private fun name(event: Event): String {
    val kind = if (event is RestEvent) "rest" else "note"
    return "${article(Descriptions.durationValue(event.duration))} $kind".replaceFirstChar { it.uppercase() }
}

private fun article(word: String): String = if (word.first() in "aeiou") "an $word" else "a $word"

/** The events [selection] picks out, each once: a note's or chord's event, or a rest. */
internal fun selectedEvents(lines: List<StaffLine>, selection: Set<ElementRef>): List<EventAt> = selection
    .mapNotNull {
        when (it) {
            is ElementRef.NoteRef -> it.eventId
            is ElementRef.EventRef -> it.eventId
            else -> null
        }
    }
    .distinct()
    .mapNotNull { lines.event(it) }

/** A selection's refs with the event [id] picked out as a whole note or chord, or a rest, as it's now [event]. */
private fun Set<ElementRef>.retargeted(id: ElementId, event: Event): Set<ElementRef> = mapTo(LinkedHashSet()) {
    val refId = (it as? ElementRef.NoteRef)?.eventId ?: (it as? ElementRef.EventRef)?.eventId
    when {
        refId != id -> it
        event is RestEvent -> ElementRef.EventRef(id)
        it is ElementRef.EventRef && (event as NoteEvent).notes.size == 1 -> ElementRef.NoteRef(id, 0)
        else -> it
    }
}

/**
 * This score with the event at [at] replaced by [event], [ticks] long. A longer event takes the time of the rests
 * after it first; a shorter one leaves rests after it. Only the measures that change are rebalanced: the event's own,
 * or up to the last rest it takes, unless it can't take enough, when all the music after it moves along.
 */
internal fun Score.withLength(at: EventAt, event: Event, ticks: Int, ids: IdSource): Rebalanced {
    val place = at.place
    val size = parts[place.part].measures.size
    var until = place.measure + 1
    var taken = taking(place, event, ticks, until)
    // It took every rest up to the barline and wants more: the next measure may start with rests too.
    while (taken.left > 0 && taken.ranOut && until < size) taken = taking(place, event, ticks, ++until)
    if (taken.left > 0 && until < size) {
        until = size
        taken = taking(place, event, ticks, until)
    }
    return rebalanced(place.part, place.staff, place.measure, taken.pieces, ids, until)
}

/** The music from [place]'s measure up to [until], with [event] [ticks] long, as [taking] leaves it. */
private class Taken(val pieces: List<Piece>, val left: Int, val ranOut: Boolean)

/**
 * The music of [place]'s staff from its measure up to [until], with [event] [ticks] long: if longer, having taken
 * the time of the rests after it, with [Taken.left] how much more it needs, and [Taken.ranOut] whether it took
 * every rest up to [until]; if shorter, followed by the time it gave up.
 */
private fun Score.taking(place: EventPlace, event: Event, ticks: Int, until: Int): Taken {
    val pieces = pieces(place.part, place.staff, place.measure, until).toMutableList()
    val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == event.id }
    var delta = ticks - pieces[i].ticks
    pieces[i] = Fixed(event, ticks)
    if (delta < 0) pieces.add(i + 1, Gap(-delta))
    while (delta > 0 && i + 1 < pieces.size && pieces[i + 1].isRest) {
        val rest = pieces.removeAt(i + 1)
        if (rest.ticks >
            delta
        ) {
            pieces.add(i + 1, Gap(rest.ticks - delta, (rest as? Gap)?.id ?: (rest as Fixed).event.id))
        }
        delta -= rest.ticks
    }
    return Taken(pieces, delta.coerceAtLeast(0), ranOut = i + 1 >= pieces.size)
}

/** What a length change did besides the change itself, in words: ". Later notes on this staff moved along…". */
private fun consequences(result: Rebalanced, id: ElementId): String = buildString {
    if (id in result.split) append(". Tied over the barline")
    if (result.moved > 0) {
        val by = Lengths.tied(result.moved)?.joinToString(" and ") { article(Descriptions.durationValue(it)) }
        append(". Later notes on this staff moved along by $by")
    }
    if (result.added >
        0
    ) {
        append(". ${result.added} ${if (result.added == 1) "measure" else "measures"} added at the end")
    }
}

/** Makes each selected note or rest the length [change] gives, or refuses with [limit] if it gives null. */
private class LengthEdit(
    override val name: String,
    private val limit: (Event) -> String = { "${name(it)} can't be changed that way." },
    private val change: (Duration) -> Duration?,
) : Edit {
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val targets = selectedEvents(score.staffLines(), selection)
        if (targets.isEmpty()) return EditResult.Refused(LengthEdits.SELECT_A_NOTE_OR_REST)
        var result = score
        var said = ""
        for (id in targets.map { it.event.id }) {
            val at = result.staffLines().event(id) ?: continue
            val old = at.event
            val duration = change(old.duration) ?: return EditResult.Refused(limit(old))
            val measureRest = old is RestEvent && old.fullMeasure
            if (duration == old.duration &&
                !measureRest
            ) {
                return EditResult.Refused("It's already ${name(old).lowercaseFirst()}.")
            }
            val event = when (old) {
                is NoteEvent -> old.copy(duration = duration)
                is RestEvent -> RestEvent(old.id, duration)
            }
            val done = try {
                result.withLength(at, event, duration.ticks, ids)
            } catch (e: UnwritableLength) {
                return EditResult.Refused(e.message.orEmpty())
            }
            result = done.score
            said = "Changed to ${name(event).lowercaseFirst()}${consequences(done, id)}"
        }
        return EditResult.Done(result, selection, said)
    }
}

/** Turns each selected note into a rest of the same length, and removes any ties into it. */
private object ToRest : Edit {
    override val name = "Turn into rest"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val lines = score.staffLines()
        val notes = selectedEvents(lines, selection).filter { it.event is NoteEvent }
        if (notes.isEmpty()) return EditResult.Refused(NoteEdits.SELECT_A_NOTE)
        val changes = mutableMapOf<ElementId, Event>()
        var newSelection = selection
        for (at in notes) {
            val note = at.event as NoteEvent
            untiedInto(at, note.notes.map { it.pitch }.toSet(), changes)
            val rest = RestEvent(note.id, note.duration)
            changes[note.id] = rest
            newSelection = newSelection.retargeted(note.id, rest)
        }
        return EditResult.Done(score.replacingEvents(changes), newSelection, "Turned into a rest")
    }
}

/** Takes the selected note out of its chord. */
private object RemoveFromChord : Edit {
    override val name = "Remove from chord"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val ref = selection.singleOrNull() as? ElementRef.NoteRef
        val note = ref?.let { score.staffLines().note(it.eventId, it.noteIndex) }
        if (note == null || note.event.notes.size < 2) return EditResult.Refused("Select a note of a chord first.")
        val event = note.event
        val left = event.notes.filterIndexed { i, _ -> i != note.index }
        val changes = mutableMapOf<ElementId, Event>()
        if (left.none {
                it.pitch == note.pitch
            }
        ) {
            untiedInto(EventAt(note.line, note.position), setOf(note.pitch), changes)
        }
        changes[event.id] = event.copy(notes = left)
        val selected = ElementRef.NoteRef(event.id, minOf(note.index, left.lastIndex))
        return EditResult.Done(score.replacingEvents(changes), setOf(selected), "Removed from the chord")
    }
}

/** Adds to [changes] the event before [at] with its ties to [pitches] removed, if it has any: they'd tie to nothing. */
private fun untiedInto(at: EventAt, pitches: Set<Pitch>, changes: MutableMap<ElementId, Event>) {
    val before = at.line.events.getOrNull(at.position - 1)?.second as? NoteEvent ?: return
    val current = changes[before.id] as? NoteEvent ?: before
    if (current.notes.none { it.tiedToNext && it.pitch in pitches }) return
    changes[before.id] =
        current.copy(notes = current.notes.map { if (it.pitch in pitches) it.copy(tiedToNext = false) else it })
}

/** Turns each selected rest into a note: see [LengthEdits.toNote]. */
private class ToNote(private val step: Step?) : Edit {
    override val name = if (step == null) "Turn into a note" else "Turn into $step"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val rests = selectedEvents(score.staffLines(), selection).filter { it.event is RestEvent }
        if (rests.isEmpty()) return EditResult.Refused("Select a rest first.")
        var result = score
        var newSelection = selection
        for (id in rests.map { it.event.id }) {
            val at = result.staffLines().event(id) ?: continue
            val ticks = at.line.events[at.position].let { (place, rest) ->
                if (rest is RestEvent &&
                    rest.fullMeasure
                ) {
                    result.capacity(place.part, place.measure, place.staff)
                } else {
                    rest.duration.ticks
                }
            }
            val duration =
                Lengths.tied(ticks)?.first() ?: return EditResult.Refused(UnwritableLength().message.orEmpty())
            val note = NoteEvent(id, listOf(Note(pitchFor(result, at))), duration)
            result = try {
                result.withLength(at, note, ticks, ids).score
            } catch (e: UnwritableLength) {
                return EditResult.Refused(e.message.orEmpty())
            }
            newSelection = newSelection.retargeted(id, note)
        }
        return EditResult.Done(result, newSelection, "Turned into a note")
    }

    /** The pitch a rest at [at] becomes. */
    private fun pitchFor(score: Score, at: EventAt): Pitch {
        val place = at.place
        val key = score.keyAt(place.part, place.measure)
        val before = (at.position - 1 downTo 0).firstNotNullOfOrNull {
            (at.line.events[it].second as? NoteEvent)?.notes?.first()?.pitch
        }
        val middle = score.clefAt(place.part, place.staff, place.measure).pitchAt(MIDDLE_LINE)
        val reference = before ?: middle.copy(alter = key.alterFor(middle.step))
        return step?.let { nearest(it, reference).copy(alter = key.alterFor(it)) } ?: reference
    }
}

/** The staff step of a staff's middle line, counting the bottom line as 0. */
private const val MIDDLE_LINE = 4

/** [step] in the octave that puts it nearest [reference], natural, within the octaves notes can reach. */
internal fun nearest(step: Step, reference: Pitch): Pitch = (reference.octave - 1..reference.octave + 1)
    .filter { it in Pitch.MIN_OCTAVE..Pitch.MAX_OCTAVE }
    .map { Pitch(step, it) }
    .minBy { abs(it.diatonicIndex - reference.diatonicIndex) }

private fun String.lowercaseFirst(): String = replaceFirstChar { it.lowercase() }
