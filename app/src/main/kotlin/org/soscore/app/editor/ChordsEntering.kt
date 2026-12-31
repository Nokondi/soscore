package org.soscore.app.editor

import kotlinx.coroutines.flow.StateFlow
import org.soscore.editing.ChordEdits
import org.soscore.editing.ChordPlace
import org.soscore.editing.Edit
import org.soscore.layout.ChordTyping
import org.soscore.layout.ElementRef
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Score

/**
 * The chord symbols field, while it's open: typing the chord symbol at [place], with [text] typed so far, and
 * [original] what it was when the field came to it. [anchor] is what it's shown by: the chord symbol there, or the note
 * or rest sounding then. [label] says where it is, for screen readers: "Chord symbol, beat 2, measure 1".
 */
data class ChordEntry(
    val place: ChordPlace,
    val text: String,
    val original: String,
    val anchor: ElementRef?,
    val label: String,
)

/**
 * Entering chord symbols as lead sheets are written, beat by beat: `Ctrl+K` (as in MuseScore), or the "Add chord
 * symbol" action and menu item, opens a field above the selected note, rest or chord symbol, or at the input cursor in
 * Add mode. A chord symbol is typed as it's written ("Bbm7b5/F", [ChordTyping]); `Space` goes to the next beat,
 * `Shift+Space` to the one before, and `Enter` finishes, each keeping what's typed. Nothing typed takes a chord
 * symbol away. A name that can't be read is refused, saying what was understood, and the field stays. Each move says
 * where the field is now, and the field keeps focus, so typing goes on. Its buttons do the same by touch, Switch Access
 * and screen readers.
 */
class ChordsEntering internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val update: ((EditorUiState) -> EditorUiState) -> Unit,
    /**
     * Makes an edit if, once the edits still being made are made, the check given says it changes the score; else
     * says the status given ([EditorViewModel.Editing.editIf]).
     */
    private val edit: (Edit, (Score) -> Boolean, String) -> Unit,
) {
    /** What's been typed at each place since the field opened, as its edits may still be being made. */
    private val typed = HashMap<ChordPlace, String>()

    /** Opens the field: at the input cursor in Add mode, else at the selected note, rest or chord symbol. */
    fun open() {
        val s = state.value
        val place = if (s.mode == EditMode.ADD) {
            ChordEdits.place(s.score, s.cursor)
        } else {
            s.selection.singleOrNull()?.let { ChordEdits.place(s.score, it) }
        } ?: run {
            update { it.copy(status = SELECT_A_PLACE) }
            return
        }
        typed.clear()
        show(place, first = true)
    }

    /**
     * The field's text is now [text]. A space typed (a key, or a soft keyboard committing a word with one after it)
     * goes to the next beat, keeping what's before it: returns false then, and true where [text] is simply typed.
     */
    fun type(text: String): Boolean {
        val entry = state.value.chordEntry ?: return false
        val spaced = ' ' in text
        update { it.copy(chordEntry = entry.copy(text = text.filterNot { c -> c == ' ' })) }
        if (spaced) next()
        return !spaced
    }

    /** Keeps the chord symbol typed, and goes to the next beat, or finishes at the end of the staff. */
    fun next() {
        val entry = state.value.chordEntry ?: return
        val to = ChordEdits.next(state.value.score, entry.place)
        commit(entry, to) { if (to == null) close(entry, "End of the staff. Chord symbols done.") else show(to) }
    }

    /** Keeps the chord symbol typed, and goes back a beat. */
    fun previous() {
        val entry = state.value.chordEntry ?: return
        val to = ChordEdits.previous(state.value.score, entry.place) ?: run {
            update { it.copy(status = "This is the first beat on the staff.") }
            return
        }
        commit(entry, to) { show(to) }
    }

    /** Keeps the chord symbol typed, closes the field, and selects it. */
    fun done() {
        val entry = state.value.chordEntry ?: return
        commit(entry, null) { close(entry, "Chord symbols done.") }
    }

    /**
     * Closes the field, keeping the chord symbol typed if it can be read, and otherwise leaving the one there as it
     * was, saying why.
     */
    fun escape() {
        val entry = state.value.chordEntry ?: return
        val read = ChordTyping.read(entry.text)
        if (entry.text != entry.original && read is ChordTyping.Read.Unreadable) {
            close(entry, "Left as it was. ${read.reason}")
        } else {
            done()
        }
    }

    /** Closes the field, selecting the chord symbol, or what it was shown by. Returns what it says. */
    private fun close(entry: ChordEntry, status: String): String {
        typed.clear()
        val selected = ChordEdits.anchor(state.value.score, entry.place)
        update { it.copy(chordEntry = null, selection = setOfNotNull(selected), status = status) }
        return status
    }

    /**
     * Keeps the chord symbol typed in [entry], if it's changed, and makes the [move] it ends with ([then] is the
     * place the field goes to, null if it closes). One that can't be read is refused, saying why, and the field stays.
     * Whether it changes anything is decided once the edits still being made are made, as the score shown may not
     * have them yet. A move that changes nothing says what [move] says.
     */
    private fun commit(entry: ChordEntry, then: ChordPlace?, move: () -> String) {
        if (entry.text == entry.original) {
            move()
            return
        }
        val chord: ChordSymbol? = when (val read = ChordTyping.read(entry.text)) {
            is ChordTyping.Read.Unreadable -> {
                update { it.copy(status = read.reason) }
                return
            }

            is ChordTyping.Read.Empty -> null

            is ChordTyping.Read.Chord -> read.chord
        }
        typed[entry.place] = entry.text
        val said = move()
        val where = then?.let { where(state.value.score, it) }
        val place = entry.place
        edit(ChordEdits.set(place, chord, then, where), { score -> ChordEdits.changes(score, place, chord) }, said)
    }

    /**
     * Opens the field at [place], with its chord symbol there to change, selecting what it's shown by so the view
     * follows it. Says where it is: with how to use it, when it [first] opens.
     */
    private fun show(place: ChordPlace, first: Boolean = false): String {
        val score = state.value.score
        val where = where(score, place)
        val text = typed[place] ?: ChordEdits.chord(score, place)?.let(ChordTyping::typed).orEmpty()
        val anchor = ChordEdits.anchor(score, place)
        val entry = ChordEntry(place, text, text, anchor, "Chord symbol, ${ChordEdits.where(score, place)}")
        val said = if (first) "${entry.label}. $HOW" else where
        update { it.copy(chordEntry = entry, selection = setOfNotNull(anchor), status = said) }
        return said
    }

    private fun where(score: Score, place: ChordPlace) =
        ChordEdits.where(score, place).replaceFirstChar(Char::uppercase)

    companion object {
        const val SELECT_A_PLACE = "Select a note, rest or chord symbol to put a chord symbol above."
        const val HOW = "Type a chord such as Bbm7 or G/B. Space for the next beat, Shift Space for the one before, " +
            "Enter when done."
    }
}
