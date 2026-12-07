package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.Slur
import org.soscore.model.Slurs

/**
 * Adding, extending, shortening and removing slurs. A slur runs from the selected note or chord to a later one on its
 * staff, over any rests between; it's kept on the note it starts from (see [Slurs]).
 */
object SlurEdits {
    /** What `S` does in Edit mode: slurs the selected note to the next, or extends its slur to the note after. */
    fun addOrExtend(score: Score, selection: Set<ElementRef>): Edit = when {
        selection.firstOrNull() is ElementRef.RangeRef -> range
        startsSlur(score, selection) -> extend
        else -> add
    }

    /** Slurs the selected note or chord to the next one on its staff. */
    val add: Edit = SlurEdit("Add slur") { score, start, _ ->
        val to = notesAfter(score, start).firstOrNull() ?: return@SlurEdit null to NOTHING_AFTER
        to.id to "Slurred to ${words(to)}"
    }

    /** Extends the slur from the selected note to the next note after its end. */
    val extend: Edit = SlurEdit("Extend slur") { score, start, end ->
        if (end == null) return@SlurEdit null to NOT_A_SLUR
        val to = notesAfter(score, start).dropWhile { it.id != end }.drop(1).firstOrNull()
            ?: return@SlurEdit null to "There's no note after the slur's end to extend it to."
        to.id to "Slur extended to ${words(to)}"
    }

    /** Ends the slur from the selected note one note sooner, or removes it if it would end on its own start. */
    val shorten: Edit = SlurEdit("Shorten slur") { score, start, end ->
        if (end == null) return@SlurEdit null to NOT_A_SLUR
        val to = notesAfter(score, start).takeWhile { it.id != end }.lastOrNull()
            ?: return@SlurEdit REMOVE to "Removed the slur"
        to.id to "Slur shortened to ${words(to)}"
    }

    /** Removes the slur from the selected note. */
    val remove: Edit = SlurEdit("Remove slur") { _, _, end ->
        if (end == null) null to NOT_A_SLUR else REMOVE to "Removed the slur"
    }

    /** Slurs each staff of the selected range from its first note to its last. */
    val range: Edit = SlurRange

    /** The slur edits offered for [selection], as accessibility actions. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val at = selectedEvents(score.staffLines(), selection).singleOrNull() ?: return emptyList()
        return when {
            at.event !is NoteEvent -> emptyList()
            startsSlur(score, selection) -> listOf(extend, shorten, remove)
            notesAfter(score, at.event).any() -> listOf(add)
            else -> emptyList()
        }
    }

    /** Whether the one selected note or chord starts a slur. */
    fun startsSlur(score: Score, selection: Set<ElementRef>): Boolean {
        val event = selectedEvents(score.staffLines(), selection).singleOrNull()?.event as? NoteEvent ?: return false
        return slurEnd(score, event) != null
    }

    /** Where the slur from [event] ends, if one starts there. */
    internal fun slurEnd(score: Score, event: NoteEvent): ElementId? {
        val at = score.staffLines().event(event.id) ?: return null
        val events = at.line.events.map { it.second }
        return Slurs.of(events).firstOrNull { it.from == event.id }?.to
    }

    private const val NOT_A_SLUR = "No slur starts on it. S adds one."
    private const val NOTHING_AFTER = "There's no note after it on its staff to slur to."
}

private const val CROSSING = "That would cross another slur. Slurs can go inside one another, but not cross."

/**
 * Whether [changed] has all of the slurs [added], and keeps every other slur [score] has: all but those starting
 * where one of [added] does, which it replaces. A slur that would cross another isn't kept (see [Slurs]), and nor
 * would the one it crossed be, if it came first, so an edit that makes one is refused rather than losing either.
 */
private fun keepsSlurs(score: Score, changed: Score, added: Set<Slur>): Boolean {
    fun slurs(s: Score) = s.staffLines().flatMap { line -> Slurs.of(line.events.map { it.second }) }
    val after = slurs(changed).toSet()
    val replaced = added.mapTo(HashSet()) { it.from }
    return after.containsAll(added) && slurs(score).all { it.from in replaced || it in after }
}

/** Removes the slur, as an end. */
private val REMOVE = ElementId("")

/** The notes and chords after [start] on its staff, in order. */
private fun notesAfter(score: Score, start: Event): Sequence<NoteEvent> {
    val at = score.staffLines().event(start.id) ?: return emptySequence()
    return at.line.events.asSequence().drop(at.position + 1).mapNotNull { it.second as? NoteEvent }
}

/** A note by its pitch, or a chord by its lowest note: "E 5", "the chord on C 4". */
private fun words(note: NoteEvent): String = if (note.notes.size == 1) {
    Descriptions.pitch(note.notes[0].pitch)
} else {
    "the chord on ${Descriptions.pitch(note.notes.minBy { it.pitch.diatonicIndex }.pitch)}"
}

/**
 * Sets the end of the slur from the one selected note or chord to the one [to] gives, given the slur's end now (null
 * if it has none): a new end and what was done, [REMOVE] to remove it, or null and why not.
 */
private class SlurEdit(
    override val name: String,
    private val to: (Score, NoteEvent, ElementId?) -> Pair<ElementId?, String>,
) : Edit {
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val start = selectedEvents(score.staffLines(), selection).singleOrNull()?.event as? NoteEvent
            ?: return EditResult.Refused("Select one note or chord first.")
        val (end, said) = to(score, start, SlurEdits.slurEnd(score, start))
        val changed = end?.let {
            score.replacingEvents(mapOf(start.id to start.copy(slurTo = it.takeIf { e -> e != REMOVE })))
        }
        return when {
            end == null || changed == null -> EditResult.Refused(said)
            end != REMOVE && !keepsSlurs(score, changed, setOf(Slur(start.id, end))) -> EditResult.Refused(CROSSING)
            else -> EditResult.Done(changed, selection, said)
        }
    }
}

/** Slurs each staff of the selected range from its first note to its last. */
private object SlurRange : Edit {
    override val name = "Add slurs"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val span = Ranges.spanOf(score, selection) ?: return EditResult.Refused(MeasureEdits.SELECT_MEASURES)
        val changes = mutableMapOf<ElementId, Event>()
        for ((part, staff) in score.allStaves().subList(span.top, span.bottom + 1)) {
            val notes = (span.first..span.last).flatMap { m ->
                score.parts[part].measures.getOrNull(m)?.staves?.get(staff)?.events.orEmpty()
            }.filterIsInstance<NoteEvent>()
            val first = notes.firstOrNull() ?: continue
            if (notes.size > 1) changes[first.id] = first.copy(slurTo = notes.last().id)
        }
        val changed = score.replacingEvents(changes)
        val added = changes.values.mapNotNull { e -> (e as NoteEvent).slurTo?.let { Slur(e.id, it) } }.toSet()
        val said = if (added.size == 1) "Added a slur" else "Added ${added.size} slurs"
        return when {
            changes.isEmpty() -> EditResult.Refused("There aren't two notes on any staff of the range to slur.")
            !keepsSlurs(score, changed, added) -> EditResult.Refused(CROSSING)
            else -> EditResult.Done(changed, selection, said)
        }
    }
}
