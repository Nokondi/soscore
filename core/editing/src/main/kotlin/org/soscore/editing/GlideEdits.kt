package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.layout.GlideNames
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * Putting glissandos and slides on the selected notes and chords, or every one of a selected range, each going on to
 * the next note or chord on its staff, and taking them off. A note has one glide at most: the other kind replaces it.
 */
object GlideEdits {
    /** Puts [glide] on [selection]'s notes, or, if every one that can have it has it already, takes it off. */
    fun toggle(glide: Glide, score: Score, selection: Set<ElementRef>): Edit =
        if (on(score, selection) == glide) remove else add(glide)

    /** Puts [glide] on the selected notes, replacing the other kind. */
    fun add(glide: Glide): Edit = GlideEdit(glide)

    /** Takes the glides off the selected notes. */
    val remove: Edit = GlideEdit(null)

    /** The glide every selected note that has a next note has, if they all have the same one. */
    fun on(score: Score, selection: Set<ElementRef>): Glide? =
        gliders(score, selection).map { it.glide }.distinct().singleOrNull()

    /** Taking off the glide the one selected note or chord has, as an accessibility action and menu item. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val note = notes(score, selection).singleOrNull() ?: return emptyList()
        return listOfNotNull(note.glide?.let { remove })
    }

    /** The selected notes and chords, or those of the selected range. */
    private fun notes(score: Score, selection: Set<ElementRef>): List<NoteEvent> =
        ArticulationEdits.events(score, selection).filterIsInstance<NoteEvent>()

    /** Of the selected notes and chords, those a note or chord follows on their staff, which they can glide to. */
    internal fun gliders(score: Score, selection: Set<ElementRef>): List<NoteEvent> {
        val lines = score.staffLines()
        return notes(score, selection).filter { note ->
            val at = lines.event(note.id) ?: return@filter false
            at.line.events.getOrNull(at.position + 1)?.second is NoteEvent
        }
    }

    /** Whether [event] is a note or chord, which could glide if a note followed it. */
    internal fun isNote(event: Event) = event is NoteEvent
}

/** Puts [glide] on the selected notes, or takes theirs off if it's null. */
private class GlideEdit(private val glide: Glide?) : Edit {
    private val word = glide?.let(GlideNames::of)

    override val name = if (word != null) "Add $word" else "Remove glissando or slide"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val notes = ArticulationEdits.events(score, selection).filter(GlideEdits::isNote)
        if (notes.isEmpty()) return EditResult.Refused("Select a note or chord first.")
        val gliders = GlideEdits.gliders(score, selection)
        if (gliders.isEmpty()) {
            return EditResult.Refused(
                "A ${word ?: "glissando"} goes on to the next note, and there's none after it. Select another note.",
            )
        }
        val changes = gliders.filter { it.glide != glide }.associate { it.id to it.copy(glide = glide) }
        if (changes.isEmpty()) {
            return EditResult.Refused(if (word != null) "It has a $word already." else "There's no glide to remove.")
        }
        val what = if (changes.size == 1) "note" else "notes"
        val counted = if (notes.size > 1) " ${if (glide != null) "to" else "from"} ${changes.size} $what" else ""
        val removed = gliders.firstNotNullOfOrNull { it.glide }?.let(GlideNames::of) ?: "glide"
        val done = (if (word != null) "Added $word" else "Removed the $removed") + counted
        return EditResult.Done(score.replacingEvents(changes), selection, done)
    }
}
