package org.soscore.app.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import org.soscore.editing.ArpeggioEdits
import org.soscore.editing.ArticulationEdits
import org.soscore.editing.Edit
import org.soscore.editing.GlideEdits
import org.soscore.editing.InputCursor
import org.soscore.editing.MarkEdits
import org.soscore.layout.ElementRef
import org.soscore.model.Articulation

/**
 * One of the palette's sign buttons: articulations, clef, key, time, barline, dynamics, text or tempo, by [kind]. It
 * pops out a panel, a standard menu, so screen readers announce it as one, the arrow keys move through it and Escape
 * closes it. Choosing an item in Add mode chooses that sign for a tap on the score, or Enter, to place, as a note
 * length chooses notes; the button shows it's chosen. In Edit mode it adds the sign at the selection, replacing a
 * selected one. An articulation's item is a checkbox: in Edit mode, checked (and ticked) when the selection has it,
 * and choosing it puts it on the selected notes or takes it off; in Add mode, checked when it's the sign chosen.
 */
@Composable
internal fun SignButton(kind: SignKind, state: PaletteState, actions: PaletteActions) {
    Box {
        val armed = state.armed?.takeIf { it.kind == kind }
        PaletteButton(
            "${kind.label}…",
            selected = state.panel == kind || armed != null,
            enabled = state.canPlace,
            modifier = Modifier.clickable(enabled = state.canPlace, role = Role.Button) { actions.openPanel(kind) },
            needs = A_PLACE,
            chosen = armed?.name,
        ) {
            when {
                kind.text -> Text(kind.glyph, fontStyle = FontStyle.Italic)
                kind == SignKind.ARPEGGIOS -> ArpeggioIcon()
                else -> Glyph(kind.glyph)
            }
        }
        DropdownMenu(expanded = state.panel == kind, onDismissRequest = actions.closePanel) {
            for (choice in Signs.choices(kind)) {
                val mark = choice.mark
                val arpeggio = choice.arpeggio
                if (mark != null) {
                    MarkItem(choice, Signs.ARTICULATION_GLYPHS.getValue(mark), on = mark in state.articulations) {
                        actions.choose(kind, choice)
                    }
                } else if (arpeggio != null || choice.glide != null) {
                    val on = arpeggio?.let { it == state.arpeggio } ?: (choice.glide == state.glide)
                    MarkItem(choice, glyph = null, on = on) { actions.choose(kind, choice) }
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

/**
 * A sign that goes on notes, an articulation or an arpeggio, in its panel: its [glyph], if it has one, its name, and
 * a tick if it's [on]; a checkbox to screen readers.
 */
@Composable
private fun MarkItem(choice: SignChoice, glyph: String?, on: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = { Text(choice.label) },
    leadingIcon = glyph?.let { { Glyph(it) } },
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
 * The sign panels and their dialogs: which is open, and putting what's chosen in the score. In Add mode, the palette's
 * choices go to [arm], for a tap or Enter to place; in Edit mode, through [place], which makes the edit at the
 * selection. The inspector's go through [toSelection], which always changes the selection, as the inspector shows it.
 */
class SignPlacing internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val setState: ((EditorUiState) -> EditorUiState) -> Unit,
    private val place: ((InputCursor?) -> Edit) -> Unit,
    private val toSelection: ((InputCursor?) -> Edit) -> Unit,
    /** Puts an articulation or an arpeggio on the selected notes, or takes it off: the edit, given the selection. */
    private val mark: (EditChoice) -> Unit = {},
    /** What `<` (true) or `>` (false) does. */
    private val hairpin: (Boolean) -> Unit = {},
    /** Chooses a sign for a tap or Enter to place, in Add mode. */
    private val arm: (Armed) -> Unit = {},
) {
    /** Where the open "Other…" dialog's sign, and its name, go: where the choice that opened it would have gone. */
    private var dialogTarget: (String, (InputCursor?) -> Edit) -> Unit = placing(place)

    /** Opens [kind]'s panel, if the sign has somewhere to go: from its palette button, or Control, Shift and a key. */
    fun open(kind: SignKind) {
        if (!canPlace(state.value)) {
            setState { it.copy(status = MarkEdits.SELECT_A_PLACE) }
            return
        }
        setState { it.copy(signPanel = kind) }
    }

    fun close() = setState { it.copy(signPanel = null) }

    /**
     * Chooses [choice] from the palette: in Add mode, for a tap or Enter to place; in Edit mode, adds it at the
     * selection. For "Other…", asks for the details in [kind]'s dialog first.
     */
    fun choose(kind: SignKind, choice: SignChoice) {
        if (state.value.mode != EditMode.ADD) return choose(kind, choice, placing(place))
        val armed = Armed.of(kind, choice)
        if (armed != null) {
            close()
            arm(armed)
        } else {
            choose(kind, choice) { name, make -> arm(Armed.Sign(name, kind, make)) }
        }
    }

    /**
     * Changes the selected sign to [choice] from the inspector, in Add mode as in Edit mode, or, for "Other…", asks
     * for the details in [kind]'s dialog, whose sign then changes the selection too.
     */
    fun chooseForSelection(kind: SignKind, choice: SignChoice) = choose(kind, choice, placing(toSelection))

    private fun choose(kind: SignKind, choice: SignChoice, target: (String, (InputCursor?) -> Edit) -> Unit) {
        toggleOf(choice)?.let { toggle ->
            close()
            mark(toggle)
            return
        }
        choice.hairpin?.let { crescendo ->
            close()
            hairpin(crescendo)
            return
        }
        val make = choice.make
        setState { it.copy(signPanel = null, signDialog = if (make == null) kind else null) }
        if (make == null) dialogTarget = target else target(choice.spoken, make)
    }

    /** Adds the sign a dialog made, called [name], where the choice that opened it would have gone, and closes it. */
    fun placeFromDialog(name: String, make: (InputCursor?) -> Edit) {
        val target = dialogTarget
        closeDialog()
        target(name, make)
    }

    fun closeDialog() {
        dialogTarget = placing(place)
        setState { it.copy(signDialog = null, signDialogValues = emptyList()) }
    }

    /**
     * Opens [kind]'s dialog with its fields filled with [values], those of the selected mark, whose sign then
     * replaces it: from the mark's menu ("Change text…").
     */
    fun change(kind: SignKind, values: List<String>) {
        dialogTarget = placing(toSelection)
        setState { it.copy(signPanel = null, signDialog = kind, signDialogValues = values) }
    }

    companion object {
        /** What choosing [choice] does to the selection, if it's a sign that goes on notes and comes off again. */
        private fun toggleOf(choice: SignChoice): EditChoice? {
            val mark = choice.mark
            val arpeggio = choice.arpeggio
            val glide = choice.glide
            return when {
                mark != null -> { score, selection -> ArticulationEdits.toggle(mark, score, selection) }
                arpeggio != null -> { score, selection -> ArpeggioEdits.toggle(arpeggio, score, selection) }
                glide != null -> { score, selection -> GlideEdits.toggle(glide, score, selection) }
                else -> null
            }
        }

        /** A dialog target that makes the edit with [place], whatever the sign's called. */
        private fun placing(place: ((InputCursor?) -> Edit) -> Unit): (String, (InputCursor?) -> Edit) -> Unit =
            { _, make -> place(make) }

        /**
         * Whether a sign has somewhere to go: the cursor in Add mode, or a selected note, rest, sign or range in Edit
         * (a range's own menu offers its articulations).
         */
        fun canPlace(state: EditorUiState): Boolean = state.mode == EditMode.ADD ||
            state.selection.any {
                it is ElementRef.NoteRef || it is ElementRef.EventRef || it is ElementRef.GraceRef ||
                    it is ElementRef.RangeRef ||
                    MarkEdits.isMark(it)
            }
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

/**
 * Gives [scoreFocus] keyboard focus once the screen has settled, when what had focus has gone, or when the panel,
 * dialog or field that's [away] from the score closes: a request, not done at once, as it's made while the control is
 * being taken away, and not at all once the score itself has gone.
 */
@Composable
internal fun rememberFocusScore(scoreFocus: FocusRequester, away: Boolean): () -> Unit {
    // And when what took the keys away from the score goes, the keys come back to it.
    FocusScoreAfterSigns(away, scoreFocus)
    var asked by remember { mutableIntStateOf(0) }
    LaunchedEffect(asked) { if (asked > 0) scoreFocus.requestFocus() }
    return remember { { asked++ } }
}

/** Control and Shift with these keys open the palette's sign panels. */
private val SIGN_KEYS = SignKind.entries.associateBy { it.key }

/** Opens a sign panel if [event] is Control and Shift with its key. */
internal fun openSignPanel(event: KeyEvent, viewModel: EditorViewModel): Boolean {
    val kind = SIGN_KEYS[event.key]?.takeIf { event.isShiftPressed } ?: return false
    viewModel.signs.open(kind)
    return true
}
