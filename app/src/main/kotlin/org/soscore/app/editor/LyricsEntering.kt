package org.soscore.app.editor

import kotlinx.coroutines.flow.StateFlow
import org.soscore.editing.Edit
import org.soscore.editing.LyricEdits
import org.soscore.editing.LyricEnd
import org.soscore.layout.ElementRef
import org.soscore.model.ElementId
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * The lyrics field, while it's open: typing verse [verse] under the note or chord [eventId], with [text] typed so far.
 * [label] says where it is, for screen readers: "Lyric, verse 1, under C 4, quarter note, beat 1, measure 1".
 */
data class LyricEntry(val eventId: ElementId, val verse: Int, val text: String, val label: String)

/**
 * Entering lyrics as most notation editors do, so habits carry over: `Ctrl+L` (or the "Add lyrics" action and menu
 * item) opens a field under the selected note; typing a space ends the word and moves to the next note, a hyphen ends
 * the syllable and joins it to the next, and an underscore holds it over the next note. Rests are passed over, and
 * the end of the staff finishes. Each move says where the field is now, and the field keeps focus, so typing goes on.
 * The field's buttons do the same by touch, Switch Access and screen readers.
 */
class LyricsEntering internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val update: ((EditorUiState) -> EditorUiState) -> Unit,
    /**
     * Makes an edit if, once the edits still being made are made, the check given says it changes the score; else
     * says the status given ([EditorViewModel.Editing.editIf]).
     */
    private val edit: (Edit, (Score) -> Boolean, String) -> Unit,
    private val describe: (ElementRef) -> String,
) {
    /**
     * What's been typed under each note and verse since the field opened, as its edits may still be being made when
     * the field comes back to the note.
     */
    private val typed = HashMap<Pair<ElementId, Int>, String>()

    /** Opens the field under the selected note or syllable: the syllable's verse, or a note's first. */
    fun open() {
        val s = state.value
        val (eventId, verse) = when (val ref = s.selection.firstOrNull()) {
            is ElementRef.LyricRef -> ref.eventId to ref.verse
            is ElementRef.NoteRef -> ref.eventId to 1
            is ElementRef.EventRef -> ref.eventId to 1
            else -> null
        }?.takeIf { (id, _) -> isNote(id) } ?: run {
            update { it.copy(status = SELECT_A_NOTE) }
            return
        }
        typed.clear()
        show(eventId, verse, null)
    }

    /**
     * The field's text is now [text]. A change ending in a space, hyphen or underscore ends the syllable, as the keys
     * do: a key typed, or a soft keyboard committing or correcting a word with the space after it ("hel" to "hello ").
     * The syllable is what comes before it. Returns false then, as the field moves on, and true where [text] is simply
     * typed. Deleting back to a hyphen or space typed as text, or moving the caret, doesn't end it.
     */
    fun type(text: String): Boolean {
        val entry = state.value.lyricEntry ?: return false
        val changed = text != entry.text && !entry.text.startsWith(text)
        val end = when (text.lastOrNull()?.takeIf { changed }) {
            ' ' -> LyricEnd.WORD
            '-' -> LyricEnd.SYLLABLE
            '_' -> LyricEnd.HELD
            else -> null
        }
        update { it.copy(lyricEntry = entry.copy(text = if (end != null) text.dropLast(1) else text)) }
        if (end != null) next(end)
        return end == null
    }

    /** The field's text is now [text], typed as it's written, with any space, hyphen or underscore in it. */
    fun typeAsWritten(text: String) {
        val entry = state.value.lyricEntry ?: return
        update { it.copy(lyricEntry = entry.copy(text = text)) }
    }

    /** Ends the syllable as [end] says, and moves to the next note, or finishes at the end of the staff. */
    fun next(end: LyricEnd) {
        val entry = state.value.lyricEntry ?: return
        val to = LyricEdits.next(state.value.score, entry.eventId)
        commit(entry, end, to) {
            if (to == null) close(entry, "End of the staff. Lyrics done.") else show(to, entry.verse, entry)
        }
    }

    /** Keeps the syllable as typed, and moves back a note. */
    fun previous() {
        val entry = state.value.lyricEntry ?: return
        val to = LyricEdits.previous(state.value.score, entry.eventId) ?: run {
            update { it.copy(status = "This is the first note on the staff.") }
            return
        }
        commit(entry, LyricEnd.KEEP, to) { show(to, entry.verse, entry) }
    }

    /** Keeps the syllable as typed, and moves to the verse [by] lines below (above, if negative), under this note. */
    fun verse(by: Int) {
        val entry = state.value.lyricEntry ?: return
        val verse = entry.verse + by
        if (verse !in 1..LyricEdits.MAX_VERSES) {
            update { it.copy(status = "Verses go from 1 to ${LyricEdits.MAX_VERSES}.") }
            return
        }
        commit(entry, LyricEnd.KEEP, entry.eventId) { show(entry.eventId, verse, entry) }
    }

    /** Keeps the syllable as typed, closes the field, and selects the syllable, or its note if it has none. */
    fun done() {
        val entry = state.value.lyricEntry ?: return
        commit(entry, LyricEnd.KEEP, null) { close(entry, "Lyrics done.") }
    }

    /** Closes the field, selecting the syllable or its note. Returns what it says. */
    private fun close(entry: LyricEntry, status: String): String {
        val sung = entry.text.isNotBlank()
        val ref = if (sung) ElementRef.LyricRef(entry.eventId, entry.verse) else ElementRef.NoteRef(entry.eventId, 0)
        typed.clear()
        update { it.copy(lyricEntry = null, selection = setOf(ref), status = status) }
        return status
    }

    /**
     * Sets the syllable typed in [entry], ending as [end], if that changes it, and makes the [move] it ends with
     * ([then] is the note the field goes to). Whether it changes anything is decided once the edits still being made
     * are made: the score shown may not have them yet, and a syllable changed, then changed back before it does, must
     * still be changed back. A move that changes nothing says what [move] says.
     */
    private fun commit(entry: LyricEntry, end: LyricEnd, then: ElementId?, move: () -> String) {
        val (id, verse) = entry.eventId to entry.verse
        val text = entry.text.trim()
        typed[id to verse] = text
        val said = move()
        edit(LyricEdits.set(id, verse, text, end, then), { score ->
            LyricEdits.changes(score, id, verse, text, end)
        }, said)
    }

    /**
     * Opens the field under [eventId] in [verse], with its syllable there to change, selecting the note so the view
     * follows it. Says where it is, after a move from [from]; an edit made by the move says so itself.
     */
    private fun show(eventId: ElementId, verse: Int, from: LyricEntry?): String {
        val note = ElementRef.NoteRef(eventId, 0)
        val where = describe(note)
        val text = typed[eventId to verse] ?: LyricEdits.lyric(state.value.score, eventId, verse)?.text.orEmpty()
        val entry = LyricEntry(eventId, verse, text, "Lyric, verse $verse, under $where")
        val said = if (from == null) "${entry.label}. $HOW" else "Verse $verse, $where"
        update { it.copy(lyricEntry = entry, selection = setOf(note), status = said) }
        return said
    }

    private fun isNote(id: ElementId): Boolean =
        state.value.score.parts.asSequence().flatMap { it.measures }.flatMap { it.staves }.flatMap { it.events }
            .any { it.id == id && it is NoteEvent }

    companion object {
        const val SELECT_A_NOTE = "Select a note to put lyrics under."
        const val HOW = "Space for the next word, hyphen for the next syllable, underscore to hold, Enter when done."
    }
}
