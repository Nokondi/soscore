package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Step
import org.soscore.model.Tuplet
import org.soscore.model.Tuplets

/**
 * Entering music at the [InputCursor] in Add mode. Something entered on a rest takes the rest's time, and the time of
 * the rests after it if it's longer; entered on a note, or where there are no rests to take, it goes in and the
 * music after it moves along (see [changed]). The cursor then moves on past it, and it's selected, so it can be
 * sharpened, tied, or made a chord.
 */
object Entry {
    /**
     * A note [duration] long at [cursor]: [step] in the octave nearest the note before, or the cursor's pitch if
     * [step] is null. Its sharp or flat is the one a note written there without an accidental would have.
     */
    fun note(cursor: InputCursor, duration: Duration, step: Step? = null, slurFrom: ElementId? = null): Edit =
        Enter(cursor, duration, step, rest = false, slurFrom)

    /** A rest [duration] long at [cursor]. */
    fun rest(cursor: InputCursor, duration: Duration): Edit = Enter(cursor, duration, null, rest = true)

    /**
     * Adds a note to the chord just before [cursor], the one just entered: [step] in the nearest octave above the
     * chord's top note, or the cursor's pitch if [step] is null.
     */
    fun addToChord(cursor: InputCursor, step: Step? = null): Edit = AddToChord(cursor, step)

    /**
     * Adds the note at staff position [step] to the note or chord [eventId], as tapping a note at another pitch does,
     * with the sharp or flat a note written there without an accidental would have.
     */
    fun addAt(eventId: ElementId, step: Int): Edit = AddAt(eventId, step)
}

private class Enter(
    private val cursor: InputCursor,
    private val duration: Duration,
    private val step: Step?,
    private val rest: Boolean,
    /** The note an open slur starts on, which a note entered now ends: Add mode's slurring, with `S`. */
    private val slurFrom: ElementId? = null,
) : Edit {
    override val name = if (rest) "Enter rest" else "Enter note"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val c = Cursors.valid(score, cursor)
        val pitch = pitchFor(score, c)
        // Entered in a tuplet, it's in the tuplet too.
        val tuplet = score.tupletAt(c)
        val length = if (tuplet == null) {
            duration
        } else {
            runCatching { duration.copy(tuplet = tuplet) }.getOrNull()
                ?: return EditResult.Refused(NoRoomInTuplet(tuplet).message.orEmpty())
        }
        // In a tuplet, what's entered on a note takes its place, so the note is named.
        val replaced = (score.eventAt(c) as? NoteEvent)?.takeIf { tuplet != null }
        val event: Event = if (rest) {
            RestEvent(ids.next(), length)
        } else {
            NoteEvent(ids.next(), listOf(Note(pitch)), length)
        }
        val result = try {
            score.withEntry(c, Fixed(event), ids)
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        // A note tied into what now follows it, a different note or a rest, loses that tie.
        val untied = result.score.withoutBrokenTieInto(event.id)
        val slurred = if (rest) null else slurFrom?.let { untied.slurredTo(it, event.id) }
        val entered = slurred ?: untied
        val step = if (rest) c.step else score.clefAt(c.part, c.staff, c.measure).staffStep(pitch)
        val after = Cursors.advanced(entered, c.copy(step = step), length.ticks)
        val selected = if (rest) ElementRef.EventRef(event.id) else ElementRef.NoteRef(event.id, 0)
        val instead = replaced?.let { " in place of ${noteWords(it)}" }.orEmpty()
        val slur = if (slurred != null) ", slurred" else ""
        val done = "Entered$instead$slur${consequences(result, event.id)}"
        return EditResult.Done(entered, setOf(selected), done, after)
    }

    private fun pitchFor(score: Score, c: InputCursor): Pitch {
        val here = Cursors.pitch(score, c)
        val letter = step ?: return here
        val before = score.noteBefore(c)?.notes?.first()?.pitch ?: here
        return score.inEffect(c.part, c.staff, c.measure, c.tick, nearest(letter, before))
    }
}

private class AddToChord(private val cursor: InputCursor, private val step: Step?) : Edit {
    override val name = "Add to chord"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val c = Cursors.valid(score, cursor)
        val chord =
            score.noteBefore(c) ?: return EditResult.Refused("There's no note just before the cursor to add to.")
        val top = chord.notes.maxBy { it.pitch.diatonicIndex }.pitch
        val natural = step?.let { above(it, top) } ?: score.clefAt(c.part, c.staff, c.measure).pitchAt(c.step)
        return score.adding(chord, natural)
    }

    /** [step] in the lowest octave above [top], natural. */
    private fun above(step: Step, top: Pitch): Pitch =
        (top.octave..top.octave + 1).map { Pitch(step, it) }.first { it.diatonicIndex > top.diatonicIndex }
}

private class AddAt(private val eventId: ElementId, private val step: Int) : Edit {
    override val name = "Add to chord"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val at = score.staffLines().event(eventId)
        val chord = at?.event as? NoteEvent ?: return EditResult.Refused("There's no note there to add to.")
        val place = at.place
        return score.adding(chord, score.clefAt(place.part, place.staff, place.measure).pitchAt(step))
    }
}

/**
 * This score with [natural] added to [chord], with the sharp or flat a note written there without an accidental
 * would have, and the new note selected; or refused if the chord has a note at that position already, or the note
 * would be outside the octaves notes can have.
 */
private fun Score.adding(chord: NoteEvent, natural: Pitch): EditResult {
    val at = staffLines().event(chord.id)!!.place
    val start = placedIn(at.part, at.staff, at.measure).first { it.event.id == chord.id }.start
    val pitch = inEffect(at.part, at.staff, at.measure, start, natural)
    val refusal = outOfRange(natural)
        ?: "There's already a note there in this chord.".takeIf {
            chord.notes.any { it.pitch.diatonicIndex == pitch.diatonicIndex }
        }
    if (refusal != null) return EditResult.Refused(refusal)
    val notes = (chord.notes + Note(pitch)).sortedBy { it.pitch.diatonicIndex }
    val changed = replacingEvents(mapOf(chord.id to chord.copy(notes = notes)))
    val index = notes.indexOfFirst { it.pitch == pitch }
    return EditResult.Done(
        changed,
        setOf(ElementRef.NoteRef(chord.id, index)),
        "Added ${Descriptions.pitch(pitch)} to the chord",
    )
}

/** The note or chord ending where [c] is, on its staff, across a barline if it's at a measure's start; or null. */
internal fun Score.noteBefore(c: InputCursor): NoteEvent? {
    val (measure, tick) = endBefore(c) ?: return null
    return placedIn(c.part, c.staff, measure).firstOrNull { it.end == tick }?.event as? NoteEvent
}

/**
 * This score with [entered] (an event, or a new tuplet group) entered at [c]: on a rest, it takes the rest's time
 * from [c] on (the rest before [c] stays); at a note, or at the end of the staff, it goes in before it. An event
 * entered in a tuplet goes in it (see [TupletFrames]); a new tuplet can't go in one.
 */
internal fun Score.withEntry(c: InputCursor, entered: Piece, ids: IdSource): Rebalanced =
    changed(c.part, c.staff, c.measure, ids) { pieces ->
        var start = 0
        var i = 0
        while (i < pieces.size && start + pieces[i].ticks <= c.tick) start += pieces[i++].ticks
        val here = pieces.getOrNull(i)
        val event = (entered as? Fixed)?.event
        when {
            here is Bundle && event?.duration?.tuplet != null -> {
                pieces[i] = Bundle(TupletFrames.withEntry(here.events, c.tick - start, event, ids))
                Change(i, 0)
            }

            here is Bundle && (start < c.tick || (entered is Bundle && here.isRest)) ->
                throw TupletInTuplet(here.tuplet)

            here == null || !here.isRest -> {
                pieces.add(i, entered)
                Change(i, entered.ticks)
            }

            else -> {
                val rest = pieces.removeAt(i)
                val before = c.tick - start
                if (before > 0) pieces.add(i++, Gap(before, rest.restId))
                pieces.add(i, entered)
                Change(i, entered.ticks - (rest.ticks - before))
            }
        }
    }

/** This score with the slur from [from] ending on [to], or null if [from] isn't a note before [to] any more. */
private fun Score.slurredTo(from: ElementId, to: ElementId): Score? {
    val start = staffLines().event(from)?.event as? NoteEvent ?: return null
    val changed = replacingEvents(mapOf(from to start.copy(slurTo = to)))
    return changed.takeIf { SlurEdits.slurEnd(it, start) == to }
}

/** The event at [c] on its staff, if there's one there. */
internal fun Score.eventAt(c: InputCursor): Event? =
    placedIn(c.part, c.staff, c.measure).firstOrNull { c.tick in it.start until it.end }?.event

/** A note by its pitch, "D 5", or a chord by its notes, "the chord of C 5 and E 5". */
private fun noteWords(note: NoteEvent): String = if (note.notes.size == 1) {
    Descriptions.pitch(note.notes[0].pitch)
} else {
    "the chord of " + note.notes.map { Descriptions.pitch(it.pitch) }.let {
        it.dropLast(1).joinToString(", ") + " and " + it.last()
    }
}

/**
 * The tuplet something entered at [c] goes into: the one the rest there is in, or the one [c] is inside, where it
 * takes the place of a note there. At the start of a tuplet, on a note, there's none: what's entered goes before
 * the tuplet, as it goes before any note.
 */
internal fun Score.tupletAt(c: InputCursor): Tuplet? {
    val placed = placedIn(c.part, c.staff, c.measure)
    val i = placed.indexOfFirst { c.tick in it.start until it.end }.takeIf { it >= 0 } ?: return null
    val event = placed[i].event
    val tuplet = event.duration.tuplet ?: return null
    val groupStart = Tuplets.groups(placed.map { it.event }).first { i in it }.first
    return tuplet.takeIf { event is RestEvent || i != groupStart }
}

/** Why [pitch] can't be written, if it's above or below the octaves notes can have; or null if it can. */
private fun outOfRange(pitch: Pitch): String? = when {
    pitch.octave > Pitch.MAX_OCTAVE -> "${Descriptions.pitch(Pitch(Step.B, Pitch.MAX_OCTAVE))} is as high as notes go."
    pitch.octave < Pitch.MIN_OCTAVE -> "${Descriptions.pitch(Pitch(Step.C, Pitch.MIN_OCTAVE))} is as low as notes go."
    else -> null
}
