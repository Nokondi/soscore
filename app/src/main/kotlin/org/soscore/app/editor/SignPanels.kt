package org.soscore.app.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontStyle
import kotlinx.coroutines.flow.StateFlow
import org.soscore.editing.Edit
import org.soscore.editing.InputCursor
import org.soscore.editing.MarkEdits
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation

/**
 * One of the palette's sign buttons: articulations, clef, key, time, barline, dynamics, text or tempo, by [kind]. It
 * pops out a panel, a standard menu, so screen readers announce it as one, the arrow keys move through it and Escape
 * closes it. Choosing an item adds that sign at the input cursor in Add mode, or at the selection in Edit mode,
 * replacing a selected one. An articulation's item is a checkbox, checked (and ticked) when the selection has it;
 * choosing it puts it on the selected notes, or the note just entered, or takes it off.
 */
@Composable
internal fun SignButton(kind: SignKind, state: PaletteState, actions: PaletteActions) {
    Box {
        PaletteButton(
            "${kind.label}…",
            selected = state.panel == kind,
            enabled = state.canPlace,
            modifier = Modifier.clickable(enabled = state.canPlace, role = Role.Button) { actions.openPanel(kind) },
            needs = A_PLACE,
        ) {
            if (kind.text) Text(kind.glyph, fontStyle = FontStyle.Italic) else Glyph(kind.glyph)
        }
        DropdownMenu(expanded = state.panel == kind, onDismissRequest = actions.closePanel) {
            for (choice in Signs.choices(kind)) {
                val mark = choice.mark
                if (mark != null) {
                    ArticulationItem(choice, mark, on = mark in state.articulations) { actions.choose(kind, choice) }
                } else {
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        modifier = Modifier.semantics { contentDescription = choice.spoken },
                        onClick = { actions.choose(kind, choice) },
                    )
                }
            }
        }
    }
}

/** An articulation in its panel: its sign, its name, and a tick if it's [on]; a checkbox to screen readers. */
@Composable
private fun ArticulationItem(choice: SignChoice, mark: Articulation, on: Boolean, onClick: () -> Unit) =
    DropdownMenuItem(
        text = { Text(choice.label) },
        leadingIcon = { Glyph(Signs.ARTICULATION_GLYPHS.getValue(mark)) },
        trailingIcon = { Text(if (on) "✓" else "") },
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = choice.spoken
            role = Role.Checkbox
            toggleableState = ToggleableState(on)
        },
        onClick = onClick,
    )

/** What a disabled sign button needs selected, as TalkBack is told. */
private const val A_PLACE = "a note, rest or sign"

/**
 * The sign panels and their dialogs: which is open, and putting what's chosen in the score. The palette's choices go
 * through [place], which makes the edit at the input cursor in Add mode and at the selection in Edit mode; the
 * inspector's go through [toSelection], which always changes the selection, as the inspector shows the selection.
 */
class SignPlacing internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val setState: ((EditorUiState) -> EditorUiState) -> Unit,
    private val place: ((InputCursor?) -> Edit) -> Unit,
    private val toSelection: ((InputCursor?) -> Edit) -> Unit,
    /** Puts an articulation on the selected notes, or takes it off. */
    private val articulate: (Articulation) -> Unit = {},
    /** What `<` (true) or `>` (false) does. */
    private val hairpin: (Boolean) -> Unit = {},
) {
    /** Where the open "Other…" dialog's sign goes: where the choice that opened it would have gone. */
    private var dialogTarget = place

    /** Opens [kind]'s panel, if the sign has somewhere to go: from its palette button, or Control, Shift and a key. */
    fun open(kind: SignKind) {
        if (!canPlace(state.value)) {
            setState { it.copy(status = MarkEdits.SELECT_A_PLACE) }
            return
        }
        setState { it.copy(signPanel = kind) }
    }

    fun close() = setState { it.copy(signPanel = null) }

    /** Adds [choice] from the palette, or, for "Other…", asks for the details in [kind]'s dialog. */
    fun choose(kind: SignKind, choice: SignChoice) = choose(kind, choice, place)

    /**
     * Changes the selected sign to [choice] from the inspector, in Add mode as in Edit mode, or, for "Other…", asks
     * for the details in [kind]'s dialog, whose sign then changes the selection too.
     */
    fun chooseForSelection(kind: SignKind, choice: SignChoice) = choose(kind, choice, toSelection)

    private fun choose(kind: SignKind, choice: SignChoice, target: ((InputCursor?) -> Edit) -> Unit) {
        choice.mark?.let { mark ->
            close()
            articulate(mark)
            return
        }
        choice.hairpin?.let { crescendo ->
            close()
            hairpin(crescendo)
            return
        }
        val make = choice.make
        setState { it.copy(signPanel = null, signDialog = if (make == null) kind else null) }
        if (make == null) dialogTarget = target else target(make)
    }

    /** Adds the sign a dialog made where the choice that opened it would have gone, and closes it. */
    fun placeFromDialog(make: (InputCursor?) -> Edit) {
        val target = dialogTarget
        closeDialog()
        target(make)
    }

    fun closeDialog() {
        dialogTarget = place
        setState { it.copy(signDialog = null, signDialogValues = emptyList()) }
    }

    /**
     * Opens [kind]'s dialog with its fields filled with [values], those of the selected mark, whose sign then
     * replaces it: from the mark's menu ("Change text…").
     */
    fun change(kind: SignKind, values: List<String>) {
        dialogTarget = toSelection
        setState { it.copy(signPanel = null, signDialog = kind, signDialogValues = values) }
    }

    companion object {
        /** Whether a sign has somewhere to go: the cursor in Add mode, or a selected note, rest or sign in Edit. */
        fun canPlace(state: EditorUiState): Boolean = state.mode == EditMode.ADD ||
            state.selection.any { it is ElementRef.NoteRef || it is ElementRef.EventRef || MarkEdits.isMark(it) }
    }
}

/**
 * When a sign panel or its dialog closes ([open] turns false), the keys go back to the score through [scoreFocus],
 * so typing notes goes on.
 */
@Composable
internal fun FocusScoreAfterSigns(open: Boolean, scoreFocus: FocusRequester) {
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        if (wasOpen && !open) scoreFocus.requestFocus()
        wasOpen = open
    }
}

/** Control and Shift with these keys open the palette's sign panels. */
private val SIGN_KEYS = SignKind.entries.associateBy { it.key }

/** Opens a sign panel if [event] is Control and Shift with its key. */
internal fun openSignPanel(event: KeyEvent, viewModel: EditorViewModel): Boolean {
    val kind = SIGN_KEYS[event.key]?.takeIf { event.isShiftPressed } ?: return false
    viewModel.signs.open(kind)
    return true
}
