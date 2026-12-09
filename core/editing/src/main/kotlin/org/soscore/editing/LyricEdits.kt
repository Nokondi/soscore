package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.text
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.Syllabic

/** How a syllable typed in the lyrics field ends: what the key or button that ended it said to do. */
enum class LyricEnd {
    /** The end of a word: the next note's syllable starts the next word (`Space`). */
    WORD,

    /** The end of a syllable, joined to the next by a hyphen (`-`). */
    SYLLABLE,

    /** Held over the next note: the end of its word, drawn with an extender (`_`). */
    HELD,

    /** As it was: a syllable changed in place keeps its place in its word (moving back, or finishing). */
    KEEP,
}

/** Entering lyrics, a syllable at a time, as the lyrics field does: setting them, and finding the notes to go to. */
object LyricEdits {
    /** The most verses the editor enters. */
    const val MAX_VERSES = 8

    /**
     * Sets verse [verse] of the note or chord [eventId] to [text], ending as [end], then selects the note [then] goes
     * to, or the syllable itself if there's none. Empty [text] takes away the syllable there; held, with nothing
     * typed, the syllable before is held over this note too.
     */
    fun set(eventId: ElementId, verse: Int, text: String, end: LyricEnd, then: ElementId?): Edit =
        SetLyric(eventId, verse, text.trim(), end, then)

    /**
     * Takes away the selected syllable. The syllable before it in its word ends the word there, and the one after
     * starts one, so no hyphen is left joining them across the gap.
     */
    val remove: Edit = RemoveLyric

    /**
     * Makes the selected syllable [lyric]: its text, its place in its word, whether it's held, or its verse, which it
     * moves to, if that verse has no syllable on the note already.
     */
    fun change(lyric: Lyric): Edit = ChangeLyric(lyric)

    /** The edits offered for [selection] as actions: removing a selected syllable. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> =
        if (selected(score, selection) != null) listOf(remove) else emptyList()

    /** The selected syllable, with its note, or null if a single syllable isn't selected. */
    internal fun selected(score: Score, selection: Set<ElementRef>): Pair<EventAt, Lyric>? {
        val ref = selection.singleOrNull() as? ElementRef.LyricRef ?: return null
        val at = score.staffLines().event(ref.eventId) ?: return null
        val lyric = (at.event as? NoteEvent)?.lyric(ref.verse) ?: return null
        return at to lyric
    }

    /** Whether setting [eventId]'s verse [verse] to [text], ending as [end], would change anything. */
    fun changes(score: Score, eventId: ElementId, verse: Int, text: String, end: LyricEnd): Boolean =
        SetLyric(eventId, verse, text.trim(), end, null).changed(score) != null

    /** The lyric of verse [verse] sung to [eventId], if any. */
    fun lyric(score: Score, eventId: ElementId, verse: Int): Lyric? =
        (score.staffLines().event(eventId)?.event as? NoteEvent)?.lyric(verse)

    /** The note or chord after [eventId] on its staff, across barlines, past rests; null at the end of the staff. */
    fun next(score: Score, eventId: ElementId): ElementId? = step(score, eventId, 1)

    /** The note or chord before [eventId] on its staff, across barlines, past rests; null at its start. */
    fun previous(score: Score, eventId: ElementId): ElementId? = step(score, eventId, -1)

    private fun step(score: Score, eventId: ElementId, by: Int): ElementId? {
        val at = score.staffLines().event(eventId) ?: return null
        return generateSequence(at.position + by) { it + by }
            .takeWhile { it in at.line.events.indices }
            .map { at.line.events[it].second }
            .firstOrNull { it is NoteEvent }?.id
    }
}

private class SetLyric(
    private val eventId: ElementId,
    private val verse: Int,
    private val text: String,
    private val end: LyricEnd,
    private val then: ElementId?,
) : Edit {
    override val name = "Enter lyric"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val changes = changed(score) ?: return EditResult.Refused("No change to the lyric.")
        val after = score.replacingEvents(changes)
        val selected: ElementRef = when {
            then != null -> ElementRef.NoteRef(then, 0)
            text.isEmpty() -> ElementRef.NoteRef(eventId, 0)
            else -> ElementRef.LyricRef(eventId, verse)
        }
        val done = when {
            text.isNotEmpty() -> "Entered ${Descriptions.text(text)}"
            end == LyricEnd.HELD -> "Held over the note"
            else -> "Took away the lyric"
        }
        return EditResult.Done(after, setOf(selected), done)
    }

    /** The events this changes, or null if it changes nothing. */
    fun changed(score: Score): Map<ElementId, NoteEvent>? {
        val at = score.staffLines().event(eventId) ?: return null
        val event = at.event as? NoteEvent ?: return null
        // The syllable before, in this verse, on this staff: whether this one carries on its word.
        val before = (at.position - 1 downTo 0).asSequence()
            .mapNotNull { at.line.events[it].second as? NoteEvent }
            .firstOrNull { it.lyric(verse) != null }
        val changes = if (text.isEmpty()) cleared(at, before) else typed(event, before)
        return changes.takeIf { it.isNotEmpty() }
    }

    /**
     * Nothing typed under the note at [at]: its syllable, if any, taken away, as `Delete` does, breaking its word
     * there; and held, the syllable [before] it held over this note too, past any stop a file gave its extender.
     */
    private fun cleared(at: EventAt, before: NoteEvent?): Map<ElementId, NoteEvent> {
        val changes = HashMap<ElementId, NoteEvent>()
        if ((at.event as NoteEvent).lyric(verse) != null) changes += removal(at, verse)
        val now = before?.let { changes[it.id] ?: it }
        val held = now?.lyric(verse)
        if (end != LyricEnd.HELD || held == null) return changes
        if (!held.held) changes[now.id] = now.withLyric(verse, held.copy(held = true))
        for (k in at.line.indexOf(now.id) + 1..at.position) {
            val e = (changes[at.line.events[k].second.id] ?: at.line.events[k].second) as? NoteEvent ?: continue
            if (verse in e.extenderEnds) changes[e.id] = e.copy(extenderEnds = e.extenderEnds - verse)
        }
        return changes
    }

    /** The syllable typed, under [event], carrying on the word of the syllable [before] it if that goes on. */
    private fun typed(event: NoteEvent, before: NoteEvent?): Map<ElementId, NoteEvent> {
        val existing = event.lyric(verse)
        val joinsPrevious = before?.lyric(verse)?.syllabic?.joinsNext == true
        val lyric = when (end) {
            LyricEnd.KEEP -> existing?.copy(text = text) ?: Lyric(verse, text, Syllabic.of(joinsPrevious, false))

            else -> Lyric(
                verse,
                text,
                Syllabic.of(joinsPrevious, joinsNext = end == LyricEnd.SYLLABLE),
                held = end == LyricEnd.HELD,
                name = existing?.name,
            )
        }
        return if (lyric != existing) mapOf(event.id to event.withLyric(verse, lyric)) else emptyMap()
    }
}

private object RemoveLyric : Edit {
    override val name = "Remove lyric"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val (at, lyric) = LyricEdits.selected(score, selection) ?: return EditResult.Refused(SELECT_A_SYLLABLE)
        val done = "Removed the lyric ${Descriptions.text(lyric.text)}"
        val after = score.replacingEvents(removal(at, lyric.verse))
        return EditResult.Done(after, setOf(ElementRef.NoteRef(at.event.id, 0)), done)
    }
}

/**
 * The notes changed by taking away verse [verse]'s syllable from the note or chord at [at], as `Delete` and clearing
 * it in the lyrics field both do: the word is broken where it was, so the syllable before ends its word and the one
 * after starts one, and no hyphen joins them across the gap.
 */
private fun removal(at: EventAt, verse: Int): Map<ElementId, NoteEvent> {
    val event = at.event as NoteEvent
    val lyric = event.lyric(verse) ?: return emptyMap()
    val changes = HashMap<ElementId, NoteEvent>()
    changes[event.id] = event.withLyric(verse, null)
    val events = at.line.events.map { it.second as? NoteEvent }
    val before = events.subList(0, at.position).lastOrNull { it?.lyric(verse) != null }
    val after = events.drop(at.position + 1).firstOrNull { it?.lyric(verse) != null }
    before?.let { b ->
        val l = checkNotNull(b.lyric(verse))
        if (lyric.syllabic.joinsPrevious && l.syllabic.joinsNext) {
            changes[b.id] = b.withLyric(verse, l.copy(syllabic = Syllabic.of(l.syllabic.joinsPrevious, false)))
        }
    }
    after?.let { a ->
        val l = checkNotNull(a.lyric(verse))
        if (lyric.syllabic.joinsNext && l.syllabic.joinsPrevious) {
            changes[a.id] = a.withLyric(verse, l.copy(syllabic = Syllabic.of(false, l.syllabic.joinsNext)))
        }
    }
    return changes
}

private class ChangeLyric(private val lyric: Lyric) : Edit {
    override val name = "Change lyric"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val (at, old) = LyricEdits.selected(score, selection) ?: return EditResult.Refused(SELECT_A_SYLLABLE)
        val event = at.event as NoteEvent
        if (lyric.verse != old.verse && event.lyric(lyric.verse) != null) {
            return EditResult.Refused("The note has a syllable in verse ${lyric.verse} already.")
        }
        if (lyric == old) return EditResult.Refused("No change to the lyric.")
        val changed = event.withLyric(old.verse, null).withLyric(lyric.verse, lyric)
        val done = if (lyric.verse != old.verse) "Moved to verse ${lyric.verse}" else "Changed the lyric"
        return EditResult.Done(
            score.replacingEvents(mapOf(event.id to changed)),
            setOf(ElementRef.LyricRef(event.id, lyric.verse)),
            done,
        )
    }
}

private const val SELECT_A_SYLLABLE = "Select a syllable of the lyrics first."

/** This note or chord with [lyric] as its verse [verse], or without one if it's null. */
internal fun NoteEvent.withLyric(verse: Int, lyric: Lyric?): NoteEvent =
    copy(lyrics = (lyrics.filter { it.verse != verse } + listOfNotNull(lyric)).sortedBy { it.verse })
