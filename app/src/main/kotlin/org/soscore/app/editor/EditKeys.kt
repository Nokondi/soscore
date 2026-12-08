package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import org.soscore.editing.ArticulationEdits
import org.soscore.editing.Edit
import org.soscore.editing.HairpinEdits
import org.soscore.editing.Inspector
import org.soscore.editing.LengthEdits
import org.soscore.editing.NoteEdits
import org.soscore.editing.PedalEdits
import org.soscore.editing.SlurEdits
import org.soscore.editing.TupletEdits
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Step
import org.soscore.render.ScoreViewState
import org.soscore.render.screenBounds

/** Control with C, X and V: copy, cut and paste the selected note or rest. */
internal val CLIPBOARD_KEYS = setOf(Key.C, Key.X, Key.V)

internal fun clipboardKey(key: Key, menus: Menus) = when (key) {
    Key.C -> menus.copy()
    Key.X -> menus.cut()
    else -> menus.paste()
}

/**
 * Undo, redo, copy, cut and paste: the score's, but only once the focused control has had them, so a text field
 * being typed in (an annotation or a tempo in the inspector) undoes, copies and pastes its own text.
 */
internal fun handleEditingKey(event: KeyEvent, viewModel: EditorViewModel): Boolean {
    if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return false
    when {
        event.key == Key.Z && event.isShiftPressed -> viewModel.editing.redo()
        event.key == Key.Z -> viewModel.editing.undo()
        event.key == Key.Y -> viewModel.editing.redo()
        event.key in CLIPBOARD_KEYS -> clipboardKey(event.key, viewModel.menus)
        else -> return false
    }
    return true
}

/**
 * Keys for the context menu and swapping, in Edit mode: `Shift+F10` or the menu key open the selection's menu, by
 * it; `Alt+←/→` swap the selected note or rest with its neighbour. Returns whether the key was used.
 */
internal fun handleMenuKey(event: KeyEvent, state: EditorUiState, menus: Menus, view: ScoreViewState): Boolean {
    if (state.mode != EditMode.EDIT) return false
    val menuKey = event.key == Key.Menu || (event.key == Key.F10 && event.isShiftPressed)
    val swap = event.isAltPressed && !event.isShiftPressed &&
        (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
    when {
        menuKey -> {
            val at = state.selection.firstOrNull()?.let { view.screenBounds(state.layout, it) }
            menus.openForSelection(at?.left ?: 0f, at?.bottom ?: 0f)
        }

        swap -> menus.swap(next = event.key == Key.DirectionRight)

        else -> return false
    }
    return true
}

/** `Alt+Shift+←/→` shorten or lengthen the selected hairpin, in Edit mode. Returns whether the key was used. */
internal fun handleHairpinKey(event: KeyEvent, state: EditorUiState, editing: EditorViewModel.Editing): Boolean {
    val sideways = event.key == Key.DirectionLeft || event.key == Key.DirectionRight
    val altShift = event.isAltPressed && event.isShiftPressed
    if (state.mode != EditMode.EDIT || !altShift || !sideways) return false
    val pedal = PedalEdits.selected(state.score, state.selection) != null
    editing.edit(
        when {
            event.key == Key.DirectionRight -> if (pedal) PedalEdits.lengthen else HairpinEdits.lengthen
            else -> if (pedal) PedalEdits.shorten else HairpinEdits.shorten
        },
    )
    return true
}

/** Picks the edit to make from the score and selection as they are when it's made, such as tie or untie. */
internal typealias EditChoice = (Score, Set<ElementRef>) -> Edit

/**
 * The edit [event] asks for in Edit mode, if any:
 * - up and down arrows move the selected notes a step, or an octave with Control;
 * - plus and minus sharpen and flatten them; T ties them to the next note, or removes the tie; X turns their stems
 *   up, then down, then back to automatic; S slurs the selected note to the next, or extends its slur, and Shift S
 *   shortens it;
 * - 2 to 7 make the selected notes and rests a thirty-second to a whole, as in other notation programs (1, their
 *   sixty-fourth, explains there are none yet); the period adds or removes a dot;
 * - Control with 2 to 6 makes the selected note or rest a tuplet of that many notes, or removes it;
 * - `<` and `>` add a crescendo or diminuendo hairpin from the selected note to the next, lengthen a selected one of
 *   that kind, or change one of the other kind; across a selected range, one on each staff;
 * - Shift with P, W, N, V, O and H puts a staccato, staccatissimo, tenuto, accent, marcato or fermata on the selected
 *   notes, or takes it off ([ARTICULATION_KEYS]);
 * - Delete or Backspace turns a note into a rest, or takes a selected note out of its chord;
 * - A to G turn a selected rest into that note, or change a selected note to it.
 */
internal fun editFor(event: KeyEvent): EditChoice? {
    val fixed = fixedEdit(event)
    val tuplet = tupletKey(event)
    val mark = articulationKey(event)
    val hairpin = hairpinKind(event)
    return when {
        hairpin != null -> { score, selection -> HairpinEdits.key(hairpin, score, selection) }
        fixed != null -> { _, _ -> fixed }
        tuplet != null -> { score, selection -> TupletEdits.toggle(tuplet, score, selection) }
        mark != null -> { score, selection -> ArticulationEdits.toggle(mark, score, selection) }
        event.isCtrlPressed || event.isShiftPressed -> null
        else -> CHOSEN_KEYS[event.key]
    }
}

/** Control with 2 to 6 makes a tuplet of that many notes, or removes it: the number of notes, or null. */
internal fun tupletKey(event: KeyEvent): Int? =
    TUPLET_KEYS[event.key]?.takeIf { event.isCtrlPressed && !event.isShiftPressed && !event.isAltPressed }

private fun fixedEdit(event: KeyEvent): Edit? {
    val ctrl = event.isCtrlPressed
    return when {
        event.key == Key.DirectionUp -> if (ctrl) NoteEdits.octaveUp else NoteEdits.stepUp

        event.key == Key.DirectionDown -> if (ctrl) NoteEdits.octaveDown else NoteEdits.stepDown

        // Control with plus and minus zooms, so these edits take them without it.
        ctrl -> null

        event.key == Key.Equals && event.isShiftPressed -> NoteEdits.sharpen

        event.key in SIGN_KEYS -> SIGN_KEYS[event.key]

        event.key == Key.S && event.isShiftPressed -> SlurEdits.shorten

        // Shift with a letter will add that note to a chord, in Add mode.
        event.isShiftPressed -> null

        else -> LENGTH_KEYS[event.key] ?: LETTER_KEYS[event.key]
    }
}

/** `<` (Shift and comma) for a crescendo, `>` (Shift and period) for a diminuendo: true or false, or null. */
internal fun hairpinKind(event: KeyEvent): Boolean? {
    if (!event.isShiftPressed || event.isCtrlPressed || event.isAltPressed) return null
    return when (event.key) {
        Key.Comma -> true
        Key.Period -> false
        else -> null
    }
}

/** Shift with a key of [ARTICULATION_KEYS] puts that articulation on, or takes it off: the articulation, or null. */
internal fun articulationKey(event: KeyEvent): Articulation? =
    ARTICULATION_KEYS[event.key]?.takeIf { event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed }

/**
 * Shift with these puts an articulation on, or takes it off: P for a staccato's point, W for a staccatissimo's wedge,
 * N for tenuto and V for accent and O for marcato (as other notation programs have them), H to hold, a fermata.
 */
internal val ARTICULATION_KEYS: Map<Key, Articulation> = mapOf(
    Key.P to Articulation.STACCATO,
    Key.W to Articulation.STACCATISSIMO,
    Key.N to Articulation.TENUTO,
    Key.V to Articulation.ACCENT,
    Key.O to Articulation.MARCATO,
    Key.H to Articulation.FERMATA,
)

/** Control with these makes a tuplet of that many notes: a duplet to a sextuplet. */
internal val TUPLET_KEYS: Map<Key, Int> = mapOf(
    Key.Two to 2,
    Key.Three to 3,
    Key.Four to 4,
    Key.Five to 5,
    Key.Six to 6,
    Key.NumPad2 to 2,
    Key.NumPad3 to 3,
    Key.NumPad4 to 4,
    Key.NumPad5 to 5,
    Key.NumPad6 to 6,
)

private val SIGN_KEYS: Map<Key, Edit> = mapOf(
    Key.Plus to NoteEdits.sharpen,
    Key.NumPadAdd to NoteEdits.sharpen,
    Key.Minus to NoteEdits.flatten,
    Key.NumPadSubtract to NoteEdits.flatten,
)

/** Edits picked by what's selected when they're made. */
private val CHOSEN_KEYS: Map<Key, EditChoice> = mapOf(
    Key.T to NoteEdits::tieOrUntie,
    Key.S to SlurEdits::addOrExtend,
    Key.X to Inspector::nextStem,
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
