package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Step

/**
 * Edits to the selected notes that change no lengths: moving them up and down, sharpening and flattening, and
 * tying them to the next note. A selected chord changes as a whole; a selected note of a chord changes alone.
 * Notes tied together are one sounding note, so they change together, across barlines too.
 */
object NoteEdits {
    /** Up or down a step of the scale, taking the key signature's sharp or flat for the new note. */
    val stepUp: Edit = PitchEdit("Move up a step", "Moved up a step", { p, key -> p.step(1, key) }, ::tooHigh)
    val stepDown: Edit = PitchEdit("Move down a step", "Moved down a step", { p, key -> p.step(-1, key) }, ::tooLow)

    /** Up or down an octave, keeping the note's sharp or flat. */
    val octaveUp: Edit = PitchEdit("Move up an octave", "Moved up an octave", { p, _ -> p.octaves(1) }, ::tooHigh)
    val octaveDown: Edit =
        PitchEdit("Move down an octave", "Moved down an octave", { p, _ -> p.octaves(-1) }, ::tooLow)

    /** Up ([steps] positive) or down by [steps] steps of the scale, in the key: what dragging a note does. */
    fun steps(steps: Int): Edit {
        val way = if (steps > 0) "up" else "down"
        val count = if (kotlin.math.abs(steps) == 1) "a step" else "${kotlin.math.abs(steps)} steps"
        return PitchEdit("Move $way $count", "Moved $way $count", { p, key -> p.step(steps, key) }) {
            if (steps > 0) tooHigh(it) else tooLow(it)
        }
    }

    /** A semitone up or down, by changing the note's accidental: F to F sharp, F sharp to F double sharp. */
    val sharpen: Edit = PitchEdit("Sharpen", "Sharpened", { p, _ -> p.altered(1) }) {
        "${Descriptions.pitch(it)} can't be sharpened further."
    }
    val flatten: Edit = PitchEdit("Flatten", "Flattened", { p, _ -> p.altered(-1) }) {
        "${Descriptions.pitch(it)} can't be flattened further."
    }

    /**
     * Makes the selected notes sharp, flat or natural ([alter], from [Pitch.FLAT] to [Pitch.SHARP]), whatever they
     * were, as the palette's accidentals do: written, it shows that accidental unless the key or the measure already
     * gives it.
     */
    fun accidental(alter: Int): Edit = when (alter) {
        Pitch.SHARP -> PitchEdit("Make sharp", "Made sharp", { p, _ -> p.copy(alter = alter) }) { "" }
        Pitch.FLAT -> PitchEdit("Make flat", "Made flat", { p, _ -> p.copy(alter = alter) }) { "" }
        else -> PitchEdit("Make natural", "Made natural", { p, _ -> p.copy(alter = Pitch.NATURAL) }) { "" }
    }

    val addTie: Edit = AddTie
    val removeTie: Edit = RemoveTie

    /** Removes the selected notes' ties if they all have one, else ties them: what the tie key does. */
    fun tieOrUntie(score: Score, selection: Set<ElementRef>): Edit {
        val notes = selectedNotes(score.staffLines(), selection)
        return if (notes.isNotEmpty() && notes.all { it.tied }) removeTie else addTie
    }

    /** The edits that can be offered for [selection]: none unless it holds a note. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> =
        if (selection.any { it is ElementRef.GraceRef }) {
            listOf(stepUp, stepDown, octaveUp, octaveDown, sharpen, flatten)
        } else if (selectedNotes(score.staffLines(), selection).isEmpty()) {
            emptyList()
        } else {
            listOf(stepUp, stepDown, octaveUp, octaveDown, sharpen, flatten, tieOrUntie(score, selection))
        }

    /**
     * What letter key [step] does: turns the selected rests into that note, or changes the selected notes to it, in
     * the octave nearest, with the key signature's sharp or flat.
     */
    fun letter(step: Step): Edit = LetterEdit(step)

    internal const val SELECT_A_NOTE = "Select a note first."
}

/** See [NoteEdits.letter]. */
private class LetterEdit(private val step: Step) : Edit {
    override val name = "Change to $step"

    private val toLetter =
        PitchEdit(name, "Changed to $step", { p, key -> nearest(step, p).copy(alter = key.alterFor(step)) }) {
            "${Descriptions.pitch(it)} can't change to $step."
        }

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val events = selectedEvents(score.staffLines(), selection)
        val rests = events.isNotEmpty() && events.all { it.event is RestEvent }
        return if (rests) {
            LengthEdits.toNote(
                step,
            ).apply(score, selection, ids)
        } else {
            toLetter.apply(score, selection, ids)
        }
    }
}

/** What's selected, as the palette shows it: the first selected note's or rest's length, and the rest of it. */
class SelectionSummary(
    val duration: Duration,
    /** Whether every selected event is a rest. */
    val rest: Boolean,
    /** Whether every selected note is tied to the next. */
    val tied: Boolean,
)

/** Every edit that can be offered for a selection, as accessibility actions: the note edits, then the lengths. */
object Edits {
    /** What's selected, for the palette, or null if no note or rest is. */
    fun summary(score: Score, selection: Set<ElementRef>): SelectionSummary? {
        val lines = score.staffLines()
        val events = selectedEvents(lines, selection)
        val first = events.firstOrNull()?.event ?: return null
        val notes = selectedNotes(lines, selection)
        return SelectionSummary(
            first.duration,
            rest = events.all { it.event is RestEvent },
            tied = notes.isNotEmpty() && notes.all { it.tied },
        )
    }

    fun available(score: Score, selection: Set<ElementRef>): List<Edit> =
        NoteEdits.available(score, selection) + LengthEdits.available(score, selection) + swaps(score, selection) +
            TupletEdits.available(score, selection) + SlurEdits.available(score, selection) +
            ArticulationEdits.available(score, selection) + ArpeggioEdits.available(score, selection) +
            GlideEdits.available(score, selection) + GraceEdits.available(score, selection) +
            PedalEdits.available(score, selection) + LyricEdits.available(score, selection) +
            HairpinEdits.available(score, selection) +
            MarkEdits.available(score, selection)

    /** The first selected note's or rest's event, for copying, or null. */
    fun selectedEvent(score: Score, selection: Set<ElementRef>): Event? =
        selectedEvents(score.staffLines(), selection).firstOrNull()?.event

    /** The event [by] places along the staff from [ref]'s, as a ref to it (its first note, if a note), or null. */
    fun neighbour(score: Score, ref: ElementRef, by: Int): ElementRef? {
        val at = selectedEvents(score.staffLines(), setOf(ref)).firstOrNull() ?: return null
        val event = at.line.events.getOrNull(at.position + by)?.second ?: return null
        return if (event is NoteEvent) ElementRef.NoteRef(event.id, 0) else ElementRef.EventRef(event.id)
    }

    /** Swapping with the neighbours, offered for a selected note or rest. */
    private fun swaps(score: Score, selection: Set<ElementRef>): List<Edit> =
        if (summary(score, selection) == null) emptyList() else listOf(MoveEdits.swapPrevious, MoveEdits.swapNext)
}

private val NoteAt.tied: Boolean get() = event.notes[index].tiedToNext

/** The notes [selection] picks out: a note, or every note of a chord. */
internal fun selectedNotes(lines: List<StaffLine>, selection: Set<ElementRef>): List<NoteAt> =
    selection.flatMap { ref ->
        when (ref) {
            is ElementRef.NoteRef -> listOfNotNull(lines.note(ref.eventId, ref.noteIndex))

            is ElementRef.EventRef -> lines.note(ref.eventId, 0)
                ?.let { first -> first.event.notes.indices.map { NoteAt(first.line, first.position, it) } }
                .orEmpty()

            else -> emptyList()
        }
    }

private fun Pitch.inRange(): Pitch? = takeIf { octave in Pitch.MIN_OCTAVE..Pitch.MAX_OCTAVE }

private fun Pitch.step(steps: Int, key: KeySignature): Pitch? =
    Pitch.fromDiatonicIndex(diatonicIndex + steps).let { it.copy(alter = key.alterFor(it.step)) }.inRange()

private fun Pitch.octaves(octaves: Int): Pitch? = copy(octave = octave + octaves).inRange()

private fun Pitch.altered(by: Int): Pitch? =
    (alter + by).takeIf { it in Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP }?.let { copy(alter = it) }

private fun tooHigh(p: Pitch) = "${Descriptions.pitch(p)} is as high as notes go."

private fun tooLow(p: Pitch) = "${Descriptions.pitch(p)} is as low as notes go."

/**
 * Changes each selected note's pitch with [change], given the key at the note, or refuses with [limit] if
 * [change] gives null for one. Every note tied to a changed note gets the same pitch.
 */
internal class PitchEdit(
    override val name: String,
    private val done: String,
    private val change: (Pitch, KeySignature) -> Pitch?,
    private val limit: (Pitch) -> String,
) : Edit {
    // A selected grace note's pitch changes as a note's does.
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult =
        GraceEdits.repitched(score, selection, change, limit, done) ?: notes(score, selection)

    /** The selected notes with their pitches changed, and the notes tied to them. */
    private fun notes(score: Score, selection: Set<ElementRef>): EditResult {
        val targets = selectedNotes(score.staffLines(), selection)
        if (targets.isEmpty()) return EditResult.Refused(NoteEdits.SELECT_A_NOTE)
        val events = mutableMapOf<ElementId, NoteEvent>()
        val pitches = mutableMapOf<Pair<ElementId, Int>, Pitch>()
        for (target in targets) {
            val key = score.keyAt(target.place.part, target.place.measure)
            val pitch = change(target.pitch, key) ?: return EditResult.Refused(limit(target.pitch))
            for (note in tieChain(target)) {
                events[note.event.id] = note.event
                pitches[note.event.id to note.index] = pitch
            }
        }
        val changed = events.mapValues { (id, event) ->
            event.copy(notes = event.notes.mapIndexed { i, n -> pitches[id to i]?.let { n.copy(pitch = it) } ?: n })
        }
        // Two notes of a chord can't share a line or space.
        if (changed.values.any { e -> e.notes.map { it.pitch.diatonicIndex }.distinct().size < e.notes.size }) {
            return EditResult.Refused("There's already a note there in this chord.")
        }
        return EditResult.Done(score.replacingEvents(changed), selection, done)
    }
}

/** Ties each selected note to the note of the same pitch in the next event on its staff. */
private object AddTie : Edit {
    override val name = "Add tie"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val targets = selectedNotes(score.staffLines(), selection)
        if (targets.isEmpty()) return EditResult.Refused(NoteEdits.SELECT_A_NOTE)
        val untied = targets.filterNot { it.tied }
        if (untied.isEmpty()) return EditResult.Refused("Already tied to the next note.")
        val tieable = untied.filter { target ->
            val next = target.line.events.getOrNull(target.position + 1)?.second as? NoteEvent
            next?.notes?.any { it.pitch == target.pitch } == true
        }
        if (tieable.isEmpty()) return EditResult.Refused(nothingToTieTo(untied.first()))
        return EditResult.Done(score.withTies(tieable, tied = true), selection, "Tied to the next note")
    }

    /** Why [note] can't be tied: ties join notes of the same pitch, one straight after the other. */
    private fun nothingToTieTo(note: NoteAt): String {
        val next: Event? = note.line.events.getOrNull(note.position + 1)?.second
        return if (next is NoteEvent) {
            "Nothing to tie to: the next note isn't ${Descriptions.pitch(note.pitch)}."
        } else {
            "Nothing to tie to: there's no note straight after this one."
        }
    }
}

/** Removes the tie from each selected note to the next. */
private object RemoveTie : Edit {
    override val name = "Remove tie"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val targets = selectedNotes(score.staffLines(), selection)
        if (targets.isEmpty()) return EditResult.Refused(NoteEdits.SELECT_A_NOTE)
        val tied = targets.filter { it.tied }
        if (tied.isEmpty()) return EditResult.Refused("Not tied to the next note.")
        return EditResult.Done(score.withTies(tied, tied = false), selection, "Tie removed")
    }
}

/** This score with [notes] tied to the next note, or not. */
private fun Score.withTies(notes: List<NoteAt>, tied: Boolean): Score {
    val byEvent = notes.groupBy { it.event.id }
    val changed = byEvent.mapValues { (_, ns) ->
        val event = ns.first().event
        val indices = ns.map { it.index }.toSet()
        event.copy(notes = event.notes.mapIndexed { i, n -> if (i in indices) n.copy(tiedToNext = tied) else n })
    }
    return replacingEvents(changed)
}
