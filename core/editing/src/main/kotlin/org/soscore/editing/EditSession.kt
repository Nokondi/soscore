package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.model.IdSource
import org.soscore.model.Score

/**
 * One score being edited: the score, what's selected, and the edits that can be undone and redone.
 *
 * Each edit is kept as the score and selection before and after it, so undo and redo put back exactly what was
 * there, the selection included. The scores share everything an edit didn't change, so a long history is cheap.
 * Elements edits add take their IDs from [ids]. Every method returns what to tell the user, in words, for the
 * status line and screen readers. A session isn't thread-safe: use it from one thread at a time.
 */
class EditSession(score: Score, private val limit: Int = HISTORY, private val ids: IdSource = IdSource.RANDOM) {
    /** A score, what's selected in it, and where Add mode's input cursor is. */
    private data class Snapshot(val score: Score, val selection: Set<ElementRef>, val cursor: InputCursor)

    /** An edit that was made, by its name, with what it changed. */
    private class Step(val name: String, val before: Snapshot, val after: Snapshot)

    private var current = Snapshot(score, emptySet(), InputCursor.START)

    /** The score as it was last saved, or opened, or started; or null if it hasn't been saved as it is. */
    private var saved: Score? = score
    private var described: ScoreDescriber? = null
    private val undos = ArrayDeque<Step>()
    private val redos = ArrayDeque<Step>()

    val score: Score get() = current.score

    /**
     * Whether the score has changes since it was last saved (or opened or started): undoing back to the saved
     * score, or redoing to it, leaves none.
     */
    val unsaved: Boolean get() = current.score !== saved

    /** Notes that [score], one this session has shown, has been saved. */
    fun markSaved(score: Score) {
        saved = score
    }

    /** Notes that the score as it is hasn't been saved: it was recovered from a draft, say. */
    fun markUnsaved() {
        saved = null
    }
    val selection: Set<ElementRef> get() = current.selection
    val cursor: InputCursor get() = current.cursor

    /** The name of the edit undo would undo ("Move up a step"), or null if there's none. */
    val undoName: String? get() = undos.lastOrNull()?.name
    val redoName: String? get() = redos.lastOrNull()?.name

    /** Describes the elements of the current score in words, made when first asked for. */
    val describer: ScoreDescriber get() = described ?: ScoreDescriber(current.score).also { described = it }

    /** [ref] in words, in the current score. */
    fun describe(ref: ElementRef): String = describer.describe(ref)

    /** Selects [selection]. Selecting isn't an edit: undo doesn't go back through it. */
    fun select(selection: Set<ElementRef>) {
        current = current.copy(selection = selection)
    }

    /** Moves the input cursor to [cursor]. Like selecting, it isn't an edit, but undo puts back where it was. */
    fun moveCursor(cursor: InputCursor) {
        current = current.copy(cursor = cursor)
    }

    /** Makes [edit] to the selection. Says what was done, and what's selected now, or why nothing changed. */
    fun perform(edit: Edit): String = when (val result = edit.apply(current.score, current.selection, ids)) {
        is EditResult.Refused -> result.reason

        is EditResult.Done -> {
            // A slur or glide the edit broke (its end made a rest, say) goes, not to come back if the rest is a note
            // again.
            val score = result.score.withoutBrokenSlurs().withoutBrokenGlides()
            // A selected range takes in what's in it now.
            val selection = Ranges.refreshed(score, result.selection)
            val after = Snapshot(score, selection, result.cursor ?: current.cursor)
            undos.addLast(Step(edit.name, current, after))
            if (undos.size > limit) undos.removeFirst()
            redos.clear()
            show(after)
            result.where?.let { "${result.done}. $it" } ?: sentence(result.done)
        }
    }

    fun undo(): String {
        val step = undos.removeLastOrNull() ?: return "Nothing to undo."
        redos.addLast(step)
        show(step.before)
        return sentence("Undid ${step.name.lowercaseFirst()}")
    }

    fun redo(): String {
        val step = redos.removeLastOrNull() ?: return "Nothing to redo."
        undos.addLast(step)
        show(step.after)
        return sentence("Redid ${step.name.lowercaseFirst()}")
    }

    private fun show(snapshot: Snapshot) {
        if (snapshot.score !== current.score) described = null
        current = snapshot
    }

    /** "[what]. F sharp 4, quarter note, beat 2, measure 3": what happened, then what's selected now. */
    private fun sentence(what: String): String =
        current.selection.firstOrNull()?.let { "$what. ${describe(it)}" } ?: "$what."

    companion object {
        /** How many edits can be undone. */
        const val HISTORY = 100
    }
}

private fun String.lowercaseFirst(): String = replaceFirstChar { it.lowercase() }
