package org.soscore.app.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import org.soscore.editing.Cursors
import org.soscore.model.NoteValue
import org.soscore.model.Step
import org.soscore.render.ScoreAction
import org.soscore.render.ScoreCursor

/**
 * Keys in Add mode, while the score has focus. Returns whether the key was used.
 * - left and right arrows move the cursor by the note length, or over a note; Home and End to the staff's ends;
 * - up and down arrows move it a staff position, an octave with Control, and to the staff above or below with Alt;
 * - A to G enter that note, in the octave nearest the note before; with Shift, add it above the chord just entered;
 * - Enter enters a note at the cursor's pitch, or the sign chosen in the palette, and R a rest; Escape goes back from
 *   a chosen sign to notes; S starts a slur at the note just entered, which the
 *   notes entered next join, and S again ends it; `<` and `>` start a crescendo or diminuendo hairpin at the cursor,
 *   and either again ends it at the cursor;
 * - 2 to 7 choose the length entered, and the period dots it; Control with 2 to 6 enters a tuplet of that many
 *   notes in its time, whose notes are entered next;
 * - plus, minus and T sharpen, flatten and tie the note just entered, and Shift with P, W, N, V, O and H put an
 *   articulation on it or take it off, as in Edit mode.
 */
internal fun handleAddKey(event: KeyEvent, viewModel: EditorViewModel): Boolean {
    val action = cursorKey(event, viewModel.inputCursor) ?: armedKey(event, viewModel)
        ?: tupletEntry(event, viewModel.entering)
        ?: slurKey(event, viewModel.slurring) ?: hairpinKey(event, viewModel.hairpinning)
        ?: entryKey(event, viewModel.entering)
        ?: noteKey(event, viewModel.editing)
        ?: return false
    action()
    return true
}

private fun cursorKey(event: KeyEvent, cursor: EditorViewModel.CursorMoves): (() -> Unit)? {
    val octave = if (event.isCtrlPressed) STEPS_PER_OCTAVE else 1
    return when (event.key) {
        Key.DirectionRight -> cursor::next
        Key.DirectionLeft -> cursor::previous
        Key.DirectionUp -> if (event.isAltPressed) ({ cursor.staff(-1) }) else ({ cursor.step(octave) })
        Key.DirectionDown -> if (event.isAltPressed) ({ cursor.staff(1) }) else ({ cursor.step(-octave) })
        Key.MoveHome -> cursor::home
        Key.MoveEnd -> cursor::end
        else -> null
    }.takeUnless { event.isAltPressed && event.key in setOf(Key.DirectionLeft, Key.DirectionRight) }
}

private fun entryKey(event: KeyEvent, entering: EditorViewModel.Entering): (() -> Unit)? {
    val step = LETTERS[event.key]
    return when {
        event.isCtrlPressed || event.isAltPressed -> null
        step != null && event.isShiftPressed -> ({ entering.chord(step) })
        step != null -> ({ entering.note(step) })
        event.isShiftPressed -> null
        event.key == Key.R -> entering::rest
        event.key == Key.Period || event.key == Key.NumPadDot -> entering::dot
        event.key in LENGTHS -> ({ entering.length(LENGTHS.getValue(event.key)) })
        else -> null
    }
}

/** Enter places the sign chosen in the palette at the cursor, or a note; Escape goes back from the sign to notes. */
private fun armedKey(event: KeyEvent, viewModel: EditorViewModel): (() -> Unit)? = when {
    event.isCtrlPressed || event.isAltPressed || event.isShiftPressed -> null
    event.key == Key.Enter || event.key == Key.NumPadEnter -> viewModel.arming::placeHere
    event.key == Key.Escape && viewModel.state.value.armed != null -> viewModel.arming::disarm
    else -> null
}

/** S, alone, starts or ends the slur being entered. */
private fun slurKey(event: KeyEvent, slurring: EditorViewModel.Slurring): (() -> Unit)? {
    val alone = !event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed
    return if (event.key == Key.S && alone) slurring::toggle else null
}

/** `<` and `>` start a crescendo or diminuendo hairpin at the cursor, or end the one being entered there. */
private fun hairpinKey(event: KeyEvent, hairpinning: EditorViewModel.Hairpinning): (() -> Unit)? =
    hairpinKind(event)?.let { crescendo -> { hairpinning.toggle(crescendo) } }

/** Control with 2 to 6 enters a tuplet of that many notes at the cursor. */
private fun tupletEntry(event: KeyEvent, entering: EditorViewModel.Entering): (() -> Unit)? =
    tupletKey(event)?.let { { entering.tuplet(it) } }

/** Plus, minus, T and the articulation keys act on the note just entered, which is selected. */
private fun noteKey(event: KeyEvent, editing: EditorViewModel.Editing): (() -> Unit)? {
    val plusMinusOrTie = event.key in setOf(Key.Plus, Key.NumPadAdd, Key.Minus, Key.NumPadSubtract, Key.T) ||
        (event.key == Key.Equals && event.isShiftPressed) || articulationKey(event) != null
    if (!plusMinusOrTie || event.isCtrlPressed) return null
    val choice = editFor(event) ?: return null
    return { editing.chosen(choice) }
}

/** The cursor for the view to draw and offer to assistive technology, made again when it or what it places changes. */
@Composable
internal fun rememberScoreCursor(state: EditorUiState, viewModel: EditorViewModel): ScoreCursor? =
    remember(state.mode, state.score, state.cursor, state.armed) {
        state.scoreCursor(viewModel.entering, viewModel.arming)
    }

/** The cursor for the view to draw and offer to assistive technology, in [score]. */
internal fun EditorUiState.scoreCursor(
    entering: EditorViewModel.Entering,
    arming: EditorViewModel.Arming,
): ScoreCursor? {
    if (mode != EditMode.ADD) return null
    val c = Cursors.valid(score, cursor)
    val measures = score.parts.first().measures
    return ScoreCursor(
        measureId = measures[c.measure.coerceAtMost(measures.lastIndex)].id,
        part = c.part,
        staff = c.staff,
        offset = c.tick,
        step = c.step,
        description = Cursors.describe(score, c),
        actions = armed?.let { listOf(ScoreAction("Place ${it.name} here", arming::placeHere)) }.orEmpty() +
            entering.actions,
        place = arming::placeHere,
        placing = armed?.name ?: "note",
    )
}

private val LETTERS: Map<Key, Step> = mapOf(
    Key.A to Step.A,
    Key.B to Step.B,
    Key.C to Step.C,
    Key.D to Step.D,
    Key.E to Step.E,
    Key.F to Step.F,
    Key.G to Step.G,
)

/** Number keys as in other notation programs: 1 would be a sixty-fourth, which there's none of (null). */
private val LENGTHS: Map<Key, NoteValue?> = mapOf(
    Key.One to null,
    Key.Two to NoteValue.THIRTY_SECOND,
    Key.Three to NoteValue.SIXTEENTH,
    Key.Four to NoteValue.EIGHTH,
    Key.Five to NoteValue.QUARTER,
    Key.Six to NoteValue.HALF,
    Key.Seven to NoteValue.WHOLE,
    Key.NumPad1 to null,
    Key.NumPad2 to NoteValue.THIRTY_SECOND,
    Key.NumPad3 to NoteValue.SIXTEENTH,
    Key.NumPad4 to NoteValue.EIGHTH,
    Key.NumPad5 to NoteValue.QUARTER,
    Key.NumPad6 to NoteValue.HALF,
    Key.NumPad7 to NoteValue.WHOLE,
)

private const val STEPS_PER_OCTAVE = 7
