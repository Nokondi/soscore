package org.soscore.editing

import org.soscore.layout.ArticulationNames
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score

/**
 * Adding and removing articulations and fermatas on the selected notes and chords, or every one in a selected range;
 * a fermata on rests too. Staccato and staccatissimo replace each other, as do accent and marcato.
 */
object ArticulationEdits {
    /** Adds [mark] to [selection], or, if all of it that can have the mark has it already, removes it. */
    fun toggle(mark: Articulation, score: Score, selection: Set<ElementRef>): Edit =
        if (mark in on(score, selection)) remove(mark) else add(mark)

    /** Adds [mark] to the selection, replacing the one it can't go with. */
    fun add(mark: Articulation): Edit = ArticulationEdit(mark, adding = true)

    /** Removes [mark] from the selection. */
    fun remove(mark: Articulation): Edit = ArticulationEdit(mark, adding = false)

    /** The marks [selection] has, every note and chord of it (and every rest, for a fermata): what's on. */
    fun on(score: Score, selection: Set<ElementRef>): Set<Articulation> {
        val events = events(score, selection)
        return Articulation.entries.filterTo(mutableSetOf()) { mark ->
            val takers = events.filter { takes(it, mark) }
            takers.isNotEmpty() && takers.all { mark in it.articulations }
        }
    }

    /** Removing each mark the one selected note, chord or rest has, as accessibility actions and menu items. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val event = events(score, selection).singleOrNull() ?: return emptyList()
        return Articulation.entries.filter { it in event.articulations }.map(::remove)
    }

    /** Whether [event] can have [mark]: a note or chord any, a rest a fermata. */
    internal fun takes(event: Event, mark: Articulation) = event is NoteEvent || mark == Articulation.FERMATA

    /** The selected notes, chords and rests, or those of the selected range. */
    fun events(score: Score, selection: Set<ElementRef>): List<Event> {
        val range = selection.firstOrNull() as? ElementRef.RangeRef
        val refs = if (range != null) Ranges.selection(score, range) else selection
        return selectedEvents(score.staffLines(), refs).map { it.event }
    }

    /** The marks a note split into tied notes keeps on its first: those that start it, an accent or marcato. */
    internal fun Set<Articulation>.onFirst(): Set<Articulation> = filterTo(mutableSetOf()) { it in STARTING }

    /** The marks it keeps on its last: those that end it, staccato, tenuto, a fermata. */
    internal fun Set<Articulation>.onLast(): Set<Articulation> = filterTo(mutableSetOf()) { it !in STARTING }

    private val STARTING = setOf(Articulation.ACCENT, Articulation.MARCATO)
}

/** Adds [mark] to the selected notes (and rests, for a fermata) if [adding], or removes it. */
private class ArticulationEdit(private val mark: Articulation, private val adding: Boolean) : Edit {
    private val word = ArticulationNames.of(mark)

    override val name = if (adding) "Add $word" else "Remove $word"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val events = ArticulationEdits.events(score, selection)
        val takers = events.filter { ArticulationEdits.takes(it, mark) }
        if (takers.isEmpty()) {
            val why = if (events.isEmpty()) SELECT else "Rests can't have a $word, only a fermata. Select a note."
            return EditResult.Refused(why)
        }
        val changes = takers.filter { (mark in it.articulations) != adding }.associate { e ->
            e.id to
                e.withMarks(if (adding) e.articulations - (EXCLUSIVE[mark] ?: mark) + mark else e.articulations - mark)
        }
        if (changes.isEmpty()) {
            return EditResult.Refused(if (adding) "It has a $word already." else "There's no $word to remove.")
        }
        val done = (if (adding) "Added $word" else "Removed $word") + counted(changes.values, events.size)
        return EditResult.Done(score.replacingEvents(changes), selection, done)
    }

    /** Nothing for one note or rest; " to 3 notes", " from 2 rests", " to 4 notes and rests" for several. */
    private fun counted(changed: Collection<Event>, selected: Int): String {
        if (selected <= 1) return ""
        val what = when {
            changed.all { it is NoteEvent } -> if (changed.size == 1) "note" else "notes"
            changed.all { it is RestEvent } -> if (changed.size == 1) "rest" else "rests"
            else -> "notes and rests"
        }
        return "${if (adding) " to" else " from"} ${changed.size} $what"
    }

    private companion object {
        const val SELECT = "Select a note or rest first."

        /** The mark each replaces. */
        val EXCLUSIVE = mapOf(
            Articulation.STACCATO to Articulation.STACCATISSIMO,
            Articulation.STACCATISSIMO to Articulation.STACCATO,
            Articulation.ACCENT to Articulation.MARCATO,
            Articulation.MARCATO to Articulation.ACCENT,
        )
    }
}

private fun Event.withMarks(marks: Set<Articulation>): Event = when (this) {
    is NoteEvent -> copy(articulations = marks)
    is RestEvent -> copy(articulations = marks)
}
