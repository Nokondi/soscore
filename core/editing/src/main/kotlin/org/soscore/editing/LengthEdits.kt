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

    /**
     * What the delete key does: clears a selected range, removes a selected mark, takes a selected note of a chord
     * out of it, or turns notes into rests.
     */
    fun deletion(score: Score, selection: Set<ElementRef>): Edit {
        if (selection.firstOrNull() is ElementRef.RangeRef) return MeasureEdits.clear
        if (selection.any { it is ElementRef.GraceRef }) return GraceEdits.remove
        if (selection.any { it is ElementRef.LyricRef }) return LyricEdits.remove
        if (selection.singleOrNull()?.let(MarkEdits::isMark) == true) return MarkEdits.remove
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

    const val SELECT_A_NOTE_OR_REST = "Select a note or rest first."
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
 * This score with the event at [at] (by default, [event]'s own ID; or [replacing]) replaced by [event], [ticks]
 * long. A longer event takes the time of the rests after it first; a shorter one leaves rests after it (see
 * [changed]). In a tuplet, [event] is in it too, and the change is made within it (see [TupletFrames]).
 */
internal fun Score.withLength(
    at: EventAt,
    event: Event,
    ticks: Int,
    ids: IdSource,
    replacing: ElementId = event.id,
): Rebalanced = changed(at.place.part, at.place.staff, at.place.measure, ids) { pieces ->
    val i = pieces.indexOfFirst { (it as? Fixed)?.event?.id == replacing }
    if (i >= 0) {
        val old = pieces[i].ticks
        pieces[i] = Fixed(event, ticks)
        Change(i, ticks - old)
    } else {
        val b = pieces.indexOfFirst { p -> p is Bundle && p.events.any { it.id == replacing } }
        pieces[b] = Bundle(TupletFrames.withLength((pieces[b] as Bundle).events, replacing, event, ids))
        Change(b, 0)
    }
}

/** [ticks] in words: "a quarter", "a half and an eighth", or a count of ticks if no notes add up to it. */
internal fun lengthWords(ticks: Int): String =
    Lengths.tied(ticks)?.joinToString(" and ") { article(Descriptions.durationValue(it)) } ?: "$ticks ticks"

/** What a change did besides the change itself, in words: ". Later notes on this staff moved along…". */
internal fun consequences(result: Rebalanced, id: ElementId): String = buildString {
    if (id in result.split) append(". Tied over the barline")
    if (result.moved > 0) {
        append(". Later notes on this staff moved along by ${lengthWords(result.moved)}")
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
            val step = result.staffLines().event(id)?.let { changed(result, it, targets.size > 1, ids) }
            if (step is EditResult.Refused) return step
            if (step is EditResult.Done) {
                result = step.score
                said = step.done
            }
        }
        result = result.untiedWhereBroken(targets.map { it.event.id })
        return when {
            said.isEmpty() -> EditResult.Refused("They're already that length.")
            targets.size > 1 -> EditResult.Done(result, selection, "Changed the notes and rests")
            else -> EditResult.Done(result, selection, said)
        }
    }

    /**
     * [score] with the event [at] changed, and what was done; or why it can't be; or null if it's already that
     * length and [inRange], where such are left as they are.
     */
    private fun changed(score: Score, at: EventAt, inRange: Boolean, ids: IdSource): EditResult? {
        val old = at.event
        // In a tuplet, the new length is in it too.
        val duration = change(old.duration.plain)?.let { d ->
            old.duration.tuplet?.let { runCatching { d.copy(tuplet = it) }.getOrNull() } ?: d
        } ?: return EditResult.Refused(limit(old))
        val measureRest = old is RestEvent && old.fullMeasure
        // A range's measure rests stay: cutting them up would only clutter the measures.
        if (inRange && measureRest) return null
        if (duration == old.duration && !measureRest) {
            return if (inRange) null else EditResult.Refused("It's already ${name(old).lowercaseFirst()}.")
        }
        val event = when (old) {
            is NoteEvent -> old.copy(duration = duration)
            is RestEvent -> RestEvent(old.id, duration)
        }
        return try {
            val done = score.withLength(at, event, duration.ticks, ids)
            val said = "Changed to ${name(event).lowercaseFirst()}${consequences(done, old.id)}"
            EditResult.Done(done.score, emptySet(), said)
        } catch (e: UnwritableLength) {
            EditResult.Refused(e.message.orEmpty())
        }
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
        // A single note can't be rolled.
        changes[event.id] = event.copy(notes = left, arpeggio = event.arpeggio.takeIf { left.size > 1 })
        val selected = ElementRef.NoteRef(event.id, minOf(note.index, left.lastIndex))
        return EditResult.Done(score.replacingEvents(changes), setOf(selected), "Removed from the chord")
    }
}

/** Adds to [changes] the event before [at] with its ties to [pitches] removed, if it has any: they'd tie to nothing. */
internal fun untiedInto(at: EventAt, pitches: Set<Pitch>, changes: MutableMap<ElementId, Event>) {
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
            // A tuplet's rest becomes a note of its length; others the longest note the time can start with.
            val duration = at.event.duration.takeIf { it.tuplet != null } ?: Lengths.tied(ticks)?.first()
                ?: return EditResult.Refused(UnwritableLength().message.orEmpty())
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

/** [step] in the octave that puts it nearest [reference], natural, within the octaves notes can reach. */
internal fun nearest(step: Step, reference: Pitch): Pitch = (reference.octave - 1..reference.octave + 1)
    .filter { it in Pitch.MIN_OCTAVE..Pitch.MAX_OCTAVE }
    .map { Pitch(step, it) }
    .minBy { abs(it.diatonicIndex - reference.diatonicIndex) }

private fun String.lowercaseFirst(): String = replaceFirstChar { it.lowercase() }
