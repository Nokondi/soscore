package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.layout.GraceNames
import org.soscore.model.ElementId
import org.soscore.model.Grace
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score

/**
 * Adding grace notes before a note, changing a grace note's pitch, and taking grace notes off. A grace note is added
 * at its note's pitch (its highest note's, for a chord), next to it, after any already there, and selected, so the
 * arrows and letters then set its pitch.
 */
object GraceEdits {
    /**
     * Adds an acciaccatura, if [slashed], or an appoggiatura, before the note or chord at [at] (in Add mode), or the
     * selected one, or the one a selected grace note goes before.
     */
    fun add(slashed: Boolean, at: InputCursor? = null): Edit = AddGrace(slashed, at)

    /** Takes off the selected grace notes (each grace chord whole). */
    val remove: Edit get() = RemoveGraces(all = false)

    /** Takes off every grace note before the selected notes. */
    val removeAll: Edit get() = RemoveGraces(all = true)

    /** Taking off the selected grace note, or the selected note's, as accessibility actions and menu items. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> = when {
        selection.any { it is ElementRef.GraceRef } -> listOf(remove)

        selectedEvents(score.staffLines(), selection).singleOrNull()?.event.let {
            it is NoteEvent &&
                it.graces.isNotEmpty()
        } ->
            listOf(removeAll)

        else -> emptyList()
    }

    /**
     * The selected grace notes with their pitches changed by [change], given the key, saying [done]; or refused,
     * saying [limit] of the pitch it couldn't change. Null if no grace note is selected.
     */
    internal fun repitched(
        score: Score,
        selection: Set<ElementRef>,
        change: (Pitch, KeySignature) -> Pitch?,
        limit: (Pitch) -> String,
        done: String,
    ): EditResult? {
        val refs = selection.filterIsInstance<ElementRef.GraceRef>()
        if (refs.isEmpty()) return null
        val changed = mutableMapOf<ElementId, NoteEvent>()
        val refused = refs.firstNotNullOfOrNull { repitch(score, it, changed, change, limit) }
        return when {
            refused != null -> refused
            changed.isEmpty() -> EditResult.Refused(NoteEdits.SELECT_A_NOTE)
            else -> EditResult.Done(score.replacingEvents(changed), selection, done)
        }
    }

    /** Puts the grace note [ref] with its pitch [change]d into [changed]; or says why it can't, with [limit]. */
    private fun repitch(
        score: Score,
        ref: ElementRef.GraceRef,
        changed: MutableMap<ElementId, NoteEvent>,
        change: (Pitch, KeySignature) -> Pitch?,
        limit: (Pitch) -> String,
    ): EditResult.Refused? {
        val at = score.staffLines().event(ref.eventId) ?: return null
        val event = changed[ref.eventId] ?: at.event as? NoteEvent ?: return null
        val grace = event.graces.getOrNull(ref.grace) ?: return null
        val old = grace.pitches.getOrNull(ref.noteIndex) ?: return null
        val pitch = change(old, score.keyAt(at.place.part, at.place.measure)) ?: return EditResult.Refused(limit(old))
        val pitches = grace.pitches.toMutableList().also { it[ref.noteIndex] = pitch }
        if (pitches.map { it.diatonicIndex }.distinct().size < pitches.size) {
            return EditResult.Refused("There's already a note there in this grace chord.")
        }
        val graces = event.graces.toMutableList().also { it[ref.grace] = grace.copy(pitches = pitches) }
        changed[ref.eventId] = event.copy(graces = graces)
        return null
    }

    /** The note a grace note goes before: the one at [at], or the selected one, or a selected grace note's. */
    internal fun noteFor(score: Score, selection: Set<ElementRef>, at: InputCursor?): org.soscore.model.Event? {
        if (at != null) return Cursors.eventAt(score, at)
        val lines = score.staffLines()
        val grace = selection.firstNotNullOfOrNull { it as? ElementRef.GraceRef }
        if (grace != null) return lines.event(grace.eventId)?.event
        return selectedEvents(lines, selection).firstOrNull()?.event
    }
}

/** Adds an acciaccatura, if [slashed], or an appoggiatura, before a note, and selects it. */
private class AddGrace(private val slashed: Boolean, private val at: InputCursor?) : Edit {
    private val word: String = GraceNames.name(slashed)

    override val name: String = "Add $word"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val event = GraceEdits.noteFor(score, selection, at)
            ?: return EditResult.Refused("Select a note or chord first, to put the $word before.")
        if (event !is NoteEvent) return EditResult.Refused("A grace note goes before a note. Select a note or chord.")
        val pitch = event.notes.maxBy { it.pitch.midi }.pitch
        val added = event.copy(graces = event.graces + Grace(listOf(pitch), NoteValue.EIGHTH, slashed))
        val ref = ElementRef.GraceRef(event.id, added.graces.lastIndex, 0)
        return EditResult.Done(score.replacingEvents(mapOf(event.id to added)), setOf(ref), "Added $word")
    }
}

/** Takes off the selected grace notes, or, if [all], every grace note before the selected notes. */
private class RemoveGraces(private val all: Boolean) : Edit {
    override val name: String = if (all) "Remove grace notes" else "Remove grace note"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val lines = score.staffLines()
        val gone: Map<org.soscore.model.ElementId, Set<Int>> = if (all) {
            selectedEvents(lines, selection).mapNotNull { at ->
                (at.event as? NoteEvent)?.takeIf { it.graces.isNotEmpty() }?.let { it.id to it.graces.indices.toSet() }
            }.toMap()
        } else {
            selection.filterIsInstance<ElementRef.GraceRef>().groupBy { it.eventId }.mapValues { (_, refs) ->
                refs.map { it.grace }.toSet()
            }
        }
        val changes = gone.mapNotNull { (id, indices) ->
            val event = lines.event(id)?.event as? NoteEvent ?: return@mapNotNull null
            id to event.copy(graces = event.graces.filterIndexed { i, _ -> i !in indices })
        }.toMap()
        if (changes.isEmpty()) return EditResult.Refused("There are no grace notes to remove.")
        val count = gone.values.sumOf { it.size }
        val first = gone.entries.first().let { (id, indices) ->
            (lines.event(id)?.event as? NoteEvent)?.graces?.getOrNull(indices.first())
        }
        val what = if (count == 1 && first != null) "the ${GraceNames.of(first)}" else "$count grace notes"
        val notes = changes.keys.map { ElementRef.NoteRef(it, 0) }.toSet<ElementRef>()
        return EditResult.Done(score.replacingEvents(changes), notes, "Removed $what")
    }
}
