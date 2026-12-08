package org.soscore.editing

import org.soscore.layout.ArpeggioNames
import org.soscore.layout.ElementRef
import org.soscore.model.Arpeggio
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * Putting arpeggios on the selected chords, or every chord of a selected range, and taking them off. A chord has one
 * arpeggio at most: another replaces it. A single note can't be given one, but one it has (from a file) can be taken
 * off; taking a chord's last but one note out takes its arpeggio off too.
 */
object ArpeggioEdits {
    /** Puts [arpeggio] on [selection]'s chords, or, if every one has it already, takes it off. */
    fun toggle(arpeggio: Arpeggio, score: Score, selection: Set<ElementRef>): Edit =
        if (on(score, selection) == arpeggio) remove else add(arpeggio)

    /** Puts [arpeggio] on the selected chords, replacing any other. */
    fun add(arpeggio: Arpeggio): Edit = ArpeggioEdit(arpeggio)

    /** Takes the arpeggio off the selected chords. */
    val remove: Edit = ArpeggioEdit(null)

    /** The arpeggio every chord of [selection] has, if they all have the same one. */
    fun on(score: Score, selection: Set<ElementRef>): Arpeggio? =
        notes(score, selection).filter { it.notes.size > 1 || it.arpeggio != null }
            .map { it.arpeggio }.distinct().singleOrNull()

    /**
     * Taking off the arpeggio the one selected note or chord has, as an accessibility action and menu item: a single
     * note can have one from a file, and it can still be taken off.
     */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val event = notes(score, selection).singleOrNull() ?: return emptyList()
        return if (event.arpeggio != null) listOf(remove) else emptyList()
    }

    /** The selected chords, or those of the selected range. */
    internal fun chords(score: Score, selection: Set<ElementRef>): List<NoteEvent> =
        notes(score, selection).filter { it.notes.size > 1 }

    /** The selected notes and chords, or those of the selected range. */
    internal fun notes(score: Score, selection: Set<ElementRef>): List<NoteEvent> =
        ArticulationEdits.events(score, selection).filterIsInstance<NoteEvent>()
}

/** Puts [arpeggio] on the selected chords, or takes theirs off if it's null. */
private class ArpeggioEdit(private val arpeggio: Arpeggio?) : Edit {
    private val word = arpeggio?.let(ArpeggioNames::of) ?: "arpeggio"

    override val name = if (arpeggio != null) "Add $word" else "Remove arpeggio"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        // Taking one off works on any note that has one, a single note from a file included.
        val chords = if (arpeggio == null) {
            ArpeggioEdits.notes(score, selection).filter { it.notes.size > 1 || it.arpeggio != null }
        } else {
            ArpeggioEdits.chords(score, selection)
        }
        if (chords.isEmpty()) {
            val selected = ArticulationEdits.events(score, selection)
            return EditResult.Refused(if (selected.isEmpty()) SELECT else "Only a chord can have an arpeggio. $SELECT")
        }
        val changes = chords.filter { it.arpeggio != arpeggio }.associate { it.id to it.copy(arpeggio = arpeggio) }
        if (changes.isEmpty()) {
            return EditResult.Refused(
                if (arpeggio !=
                    null
                ) {
                    "It has an $word already."
                } else {
                    "There's no arpeggio to remove."
                },
            )
        }
        val counted = if (chords.size > 1) " ${if (arpeggio != null) "to" else "from"} ${changes.size} chords" else ""
        val done = (if (arpeggio != null) "Added $word" else "Removed the arpeggio") + counted
        return EditResult.Done(score.replacingEvents(changes), selection, done)
    }

    private companion object {
        const val SELECT = "Select a chord first."
    }
}
