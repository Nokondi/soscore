package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import org.soscore.editing.Edit
import org.soscore.editing.LengthEdits
import org.soscore.editing.NoteEdits
import org.soscore.layout.ElementRef
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Step

/** Picks the edit to make from the score and selection as they are when it's made, such as tie or untie. */
internal typealias EditChoice = (Score, Set<ElementRef>) -> Edit

/**
 * The edit [event] asks for in Edit mode, if any:
 * - up and down arrows move the selected notes a step, or an octave with Control;
 * - plus and minus sharpen and flatten them; T ties them to the next note, or removes the tie;
 * - 2 to 7 make the selected notes and rests a thirty-second to a whole, as in other notation programs (1, their
 *   sixty-fourth, explains there are none yet); the period adds or removes a dot;
 * - Delete or Backspace turns a note into a rest, or takes a selected note out of its chord;
 * - A to G turn a selected rest into that note, or change a selected note to it.
 */
internal fun editFor(event: KeyEvent): EditChoice? {
    val fixed = fixedEdit(event)
    return when {
        fixed != null -> { _, _ -> fixed }
        event.isCtrlPressed || event.isShiftPressed -> null
        else -> CHOSEN_KEYS[event.key]
    }
}

private fun fixedEdit(event: KeyEvent): Edit? {
    val ctrl = event.isCtrlPressed
    return when {
        event.key == Key.DirectionUp -> if (ctrl) NoteEdits.octaveUp else NoteEdits.stepUp

        event.key == Key.DirectionDown -> if (ctrl) NoteEdits.octaveDown else NoteEdits.stepDown

        // Control with plus and minus zooms, so these edits take them without it.
        ctrl -> null

        event.key == Key.Equals && event.isShiftPressed -> NoteEdits.sharpen

        event.key in SIGN_KEYS -> SIGN_KEYS[event.key]

        // Shift with a letter will add that note to a chord, in Add mode.
        event.isShiftPressed -> null

        else -> LENGTH_KEYS[event.key] ?: LETTER_KEYS[event.key]
    }
}

private val SIGN_KEYS: Map<Key, Edit> = mapOf(
    Key.Plus to NoteEdits.sharpen,
    Key.NumPadAdd to NoteEdits.sharpen,
    Key.Minus to NoteEdits.flatten,
    Key.NumPadSubtract to NoteEdits.flatten,
)

/** Edits picked by what's selected when they're made. */
private val CHOSEN_KEYS: Map<Key, EditChoice> = mapOf(
    Key.T to NoteEdits::tieOrUntie,
    Key.Period to LengthEdits::dotOrUndot,
    Key.NumPadDot to LengthEdits::dotOrUndot,
    Key.Delete to LengthEdits::deletion,
    Key.Backspace to LengthEdits::deletion,
)

private val LENGTH_KEYS: Map<Key, Edit> = buildMap {
    put(Key.One, LengthEdits.sixtyFourth)
    put(Key.NumPad1, LengthEdits.sixtyFourth)
    val values = listOf(
        NoteValue.THIRTY_SECOND,
        NoteValue.SIXTEENTH,
        NoteValue.EIGHTH,
        NoteValue.QUARTER,
        NoteValue.HALF,
        NoteValue.WHOLE,
    )
    val keys = listOf(Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven)
    val pad = listOf(Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7)
    values.forEachIndexed { i, value ->
        val edit = LengthEdits.value(value)
        put(keys[i], edit)
        put(pad[i], edit)
    }
}

private val LETTER_KEYS: Map<Key, Edit> = mapOf(
    Key.A to Step.A,
    Key.B to Step.B,
    Key.C to Step.C,
    Key.D to Step.D,
    Key.E to Step.E,
    Key.F to Step.F,
    Key.G to Step.G,
).mapValues { (_, step) -> NoteEdits.letter(step) }
