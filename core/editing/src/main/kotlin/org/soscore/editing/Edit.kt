package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.model.IdSource
import org.soscore.model.Score

/**
 * A change to the score, made to what's selected. Edits are pure: the same score, selection and IDs always give the
 * same result, and the score passed in is never changed, which is what makes undo simple.
 */
interface Edit {
    /** How the edit is offered, in words, as a menu item or accessibility action: "Move up a step". */
    val name: String

    /** Makes the edit to [selection] in [score]. Any element it adds takes its ID from [ids]. */
    fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource = IdSource.RANDOM): EditResult
}

/** What came of an [Edit]. */
sealed interface EditResult {
    /**
     * The edit was made: the new [score], what's selected after it, and what was done, in words ("Tied"), and where
     * the input cursor is now, if the edit moved it. [where], if given, is said after it in place of what's selected:
     * where a field entering chord symbols has moved to, say, which the note selected for it doesn't tell.
     */
    data class Done(
        val score: Score,
        val selection: Set<ElementRef>,
        val done: String,
        val cursor: InputCursor? = null,
        val where: String? = null,
    ) : EditResult

    /** Nothing was changed, for the [reason] given in words, to tell the user. */
    data class Refused(val reason: String) : EditResult
}
