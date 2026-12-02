package org.soscore.app.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.files.OpenResult
import org.soscore.app.files.PickedFile
import org.soscore.app.files.ScoreOpener
import org.soscore.app.sample.SampleScore
import org.soscore.editing.Edit
import org.soscore.editing.EditSession
import org.soscore.editing.Edits
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Score
import org.soscore.render.ScoreAction
import org.soscore.render.ScoreTap

/** The two editing modes from the plan. */
enum class EditMode(val label: String) {
    ADD("Add"),
    EDIT("Edit"),
}

data class EditorUiState(
    val score: Score,
    val layout: ScoreLayout,
    val mode: EditMode = EditMode.EDIT,
    val selection: Set<ElementRef> = emptySet(),
    /** One line describing the last action. Shown at the bottom of the screen and read out by screen readers. */
    val status: String = "",
    /** Counts the scores shown, so the view can fit a newly opened one to the screen. */
    val document: Int = 0,
    /** The name of the open file, or null for the sample score. */
    val fileName: String? = null,
    /** True while a file is being opened. */
    val opening: Boolean = false,
    /** What the open file had that soscore can't show yet, in plain words. */
    val warnings: List<String> = emptyList(),
    /** Whether the notice about [warnings] is showing above the score, and whether their details are open. */
    val warningsNotice: Boolean = false,
    val warningDetails: Boolean = false,
    /** Why the last file couldn't be opened, while that message is showing. */
    val openError: OpenResult.Failed? = null,
    /** The names of the edits undo and redo would undo and redo ("Move up a step"), or null if there's none. */
    val undoName: String? = null,
    val redoName: String? = null,
    /** Whether the list of keyboard shortcuts is showing. */
    val shortcuts: Boolean = false,
) {
    /** What the top bar calls the score: its title, else the file's name. */
    val title: String get() = score.metadata.title.ifBlank { fileName ?: "" }
}

/**
 * Shows the sample score, or a MusicXML file the user opens, and edits it. Edit mode selects what was tapped (or
 * moved to with the keyboard), and changes the selected notes; every edit can be undone.
 * Add mode only says that placing notes is coming: its touch-only pitch preview was removed because keyboard
 * and screen-reader users couldn't reach it. Add mode's input cursor arrives later in Phase 3.
 */
class EditorViewModel : ViewModel() {
    private val layouter = ScoreLayouter()
    private val opener = ScoreOpener(layouter)

    /**
     * The score being edited. It's used only on [editor], one task at a time and in the order they were asked for,
     * so edits, undo, redo and selection changes happen in the order the user made them, and laying out a long
     * score never holds up drawing or scrolling.
     */
    private var session = EditSession(SampleScore.create())
    private val editor = Dispatchers.Default.limitedParallelism(1)

    private val _state = MutableStateFlow(EditorUiState(session.score, layouter.layout(session.score)))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Describes the score shown, which may be a moment behind the session while an edit is laid out. */
    @Volatile
    private var describer = session.describer

    /** Spoken description of [ref], for the status line and screen readers. */
    fun describe(ref: ElementRef): String = describer.describe(ref)

    /** Changes the state, keeping the edit session's selection the same as the state's. */
    private fun update(change: (EditorUiState) -> EditorUiState) {
        _state.update(change)
        val selection = _state.value.selection
        val session = session
        viewModelScope.launch(editor) { session.select(selection) }
    }

    /** Edits to the score, and undo and redo. */
    val editing = Editing()

    inner class Editing {
        /** Makes [edit] to the selection, and says what was done, or why it couldn't be. */
        fun edit(edit: Edit) = run { it.perform(edit) }

        /**
         * Makes the edit [choice] picks from the score and selection as they are when it's made, after any edits
         * still being made: tie or untie, for one.
         */
        fun chosen(choice: (Score, Set<ElementRef>) -> Edit) = run { it.perform(choice(it.score, it.selection)) }

        fun undo() = run { it.undo() }

        fun redo() = run { it.redo() }

        /**
         * The edits offered for [ref] as accessibility actions, so TalkBack and Switch Access users can make them
         * without a keyboard: each selects [ref], then makes the edit. Edits are made in Edit mode.
         */
        fun actionsFor(ref: ElementRef): List<ScoreAction> {
            if (_state.value.mode != EditMode.EDIT) return emptyList()
            return Edits.available(_state.value.score, setOf(ref)).map { action ->
                ScoreAction(action.name) {
                    update { it.copy(selection = setOf(ref)) }
                    edit(action)
                }
            }
        }

        /**
         * Runs [action] on the session, in turn with everything else asked of it, and lays out the result, both on
         * [editor]. Then shows the score, the selection, and the status [action] returns, saying what happened.
         */
        private fun run(action: (EditSession) -> String) {
            val session = session
            val selected = _state.value.selection
            viewModelScope.launch {
                val shown = withContext(editor) {
                    val status = action(session)
                    // Laying out an edited score redoes only the lines it changed.
                    Shown(
                        session.score,
                        layouter.layout(session.score),
                        session.selection,
                        status,
                        session.describer,
                        session.undoName to session.redoName,
                    )
                }
                // Another file was opened meanwhile: this edit was to the score it replaced.
                if (session !== this@EditorViewModel.session) return@launch
                describer = shown.describer
                _state.update { s ->
                    s.copy(
                        score = shown.score,
                        layout = shown.layout,
                        // Unless something else was selected meanwhile, which the session will catch up with.
                        selection = if (s.selection == selected) shown.selection else s.selection,
                        status = shown.status,
                        undoName = shown.undoRedo.first,
                        redoName = shown.undoRedo.second,
                    )
                }
            }
        }
    }

    /** What an edit, undo or redo left, laid out and described, ready to show. */
    private class Shown(
        val score: Score,
        val layout: ScoreLayout,
        val selection: Set<ElementRef>,
        val status: String,
        val describer: ScoreDescriber,
        /** The names of the edits undo and redo would undo and redo next. */
        val undoRedo: Pair<String?, String?>,
    )

    /**
     * Opens [file] off the main thread, looking up its name there too. The status line says it's opening, then
     * what was opened or why it couldn't be.
     */
    fun open(file: PickedFile) {
        if (_state.value.opening) return
        _state.update { it.copy(opening = true, status = "Opening the file") }
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { opener.open(file) }) {
                is OpenResult.Opened -> show(result)

                is OpenResult.Failed -> _state.update {
                    it.copy(
                        opening = false,
                        openError = result,
                        status = "Couldn't open ${result.name}. ${result.message}",
                    )
                }
            }
        }
    }

    private fun show(opened: OpenResult.Opened) {
        session = EditSession(opened.score)
        describer = session.describer
        update {
            it.copy(
                score = opened.score,
                layout = opened.layout,
                selection = emptySet(),
                status = openedStatus(opened),
                document = it.document + 1,
                fileName = opened.name,
                opening = false,
                warnings = opened.warnings,
                warningsNotice = opened.warnings.isNotEmpty(),
                warningDetails = false,
                undoName = null,
                redoName = null,
            )
        }
    }

    /**
     * The notice about an opened file's [EditorUiState.warnings], its details, any error opening a file, and the
     * list of keyboard shortcuts.
     */
    val notices = Notices()

    inner class Notices {
        fun showShortcuts() = _state.update { it.copy(shortcuts = true) }

        fun hideShortcuts() = _state.update { it.copy(shortcuts = false) }

        fun showDetails() = _state.update { it.copy(warningDetails = true) }

        fun hideDetails() = _state.update { it.copy(warningDetails = false) }

        fun dismiss() = _state.update { it.copy(warningsNotice = false, warningDetails = false) }

        fun dismissError() = _state.update { it.copy(openError = null) }
    }

    fun setMode(mode: EditMode) = update {
        it.copy(mode = mode, selection = emptySet(), status = if (mode == EditMode.ADD) ADD_COMING else "Edit mode")
    }

    fun toggleMode() = setMode(if (_state.value.mode == EditMode.ADD) EditMode.EDIT else EditMode.ADD)

    fun onTap(tap: ScoreTap) = update { s ->
        when (s.mode) {
            EditMode.EDIT -> s.selecting(tap.hit?.ref, ::describe)

            // Placing notes, with a keyboard and accessibility-action cursor as well as touch, is Phase 3.
            EditMode.ADD -> s.copy(status = ADD_COMING)
        }
    }

    /** Moving the selection through the score in reading order, from the keyboard. */
    val selector = Selector()

    inner class Selector {
        /** Moves the selection [delta] symbols along the reading order. */
        fun move(delta: Int) = update { s ->
            val order = s.layout.navigationOrder
            if (order.isEmpty()) return@update s
            val current = s.selection.firstOrNull()?.let(order::indexOf) ?: -1
            val target = when {
                current < 0 -> if (delta > 0) 0 else order.lastIndex
                else -> current + delta
            }
            when {
                target < 0 -> s.copy(status = "Start of score. ${describe(order.first())}")
                target > order.lastIndex -> s.copy(status = "End of score. ${describe(order.last())}")
                else -> s.selecting(order[target], ::describe)
            }
        }

        fun first() = update { s ->
            s.layout.navigationOrder.firstOrNull()?.let { s.selecting(it, ::describe) } ?: s
        }

        fun last() = update { s ->
            s.layout.navigationOrder.lastOrNull()?.let { s.selecting(it, ::describe) } ?: s
        }

        fun clear() = update { it.copy(selection = emptySet(), status = "Nothing selected") }
    }

    /** Shown when a key only works in Edit mode, saying [what] ("Moving between symbols") needs it. */
    fun explainNeedsEditMode(what: String) = _state.update {
        it.copy(status = "$what works in Edit mode. Press Control E to switch.")
    }

    companion object {
        /** Add mode's status until note placement arrives in Phase 3. */
        const val ADD_COMING = "Add mode: placing notes comes in a later version. Press Control E for Edit mode."
    }
}

/** This state with [ref] selected (or nothing, if null), and the status line saying so. */
private fun EditorUiState.selecting(ref: ElementRef?, describe: (ElementRef) -> String): EditorUiState =
    if (ref == null) {
        copy(selection = emptySet(), status = "Nothing selected")
    } else {
        copy(selection = setOf(ref), status = "Selected ${describe(ref)}")
    }

/** "Opened Sonata: 2 parts, 48 measures.", and whether some of it can't be shown. */
private fun openedStatus(opened: OpenResult.Opened): String {
    fun count(n: Int, noun: String) = "$n ${if (n == 1) noun else noun + "s"}"
    val parts = opened.score.parts.size
    val measures = opened.score.parts.maxOfOrNull { it.measures.size } ?: 0
    val title = opened.score.metadata.title.ifBlank { opened.name }
    val notice = if (opened.warnings.isEmpty()) "" else " $NOT_ALL_SHOWN"
    return "Opened $title: ${count(parts, "part")}, ${count(measures, "measure")}.$notice"
}

private const val NOT_ALL_SHOWN = "Some of it can't be shown yet: see the notice above the score."
