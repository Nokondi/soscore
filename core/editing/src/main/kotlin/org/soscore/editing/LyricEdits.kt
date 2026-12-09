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
        val existing = event.lyric(verse)
        val changes = HashMap<ElementId, NoteEvent>()
        if (text.isEmpty()) {
            if (existing != null) changes[event.id] = event.withLyric(verse, null)
            // Held with nothing typed: the syllable before holds over this note too.
            val held = before?.lyric(verse)
            if (end == LyricEnd.HELD && held != null && !held.held) {
                changes[before.id] = before.withLyric(verse, held.copy(held = true))
            }
        } else {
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
            if (lyric != existing) changes[event.id] = event.withLyric(verse, lyric)
        }
        return changes.takeIf { it.isNotEmpty() }
    }
}

/** This note or chord with [lyric] as its verse [verse], or without one if it's null. */
internal fun NoteEvent.withLyric(verse: Int, lyric: Lyric?): NoteEvent =
    copy(lyrics = (lyrics.filter { it.verse != verse } + listOfNotNull(lyric)).sortedBy { it.verse })
