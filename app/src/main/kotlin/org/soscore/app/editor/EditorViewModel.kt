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
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Score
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
) {
    /** What the top bar calls the score: its title, else the file's name. */
    val title: String get() = score.metadata.title.ifBlank { fileName ?: "" }
}

/**
 * Shows the sample score, or a MusicXML file the user opens. Edit mode selects what was tapped (or moved to with
 * the keyboard).
 * Add mode only says that placing notes is coming: its touch-only pitch preview was removed because keyboard
 * and screen-reader users couldn't reach it. Editing, and Add mode's input cursor, arrive in Phase 3.
 */
class EditorViewModel : ViewModel() {
    private val layouter = ScoreLayouter()
    private val opener = ScoreOpener(layouter)
    private val initialScore = SampleScore.create()
    private var describer = ScoreDescriber(initialScore)

    private val _state = MutableStateFlow(EditorUiState(initialScore, layouter.layout(initialScore)))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Spoken description of [ref], for the status line and screen readers. */
    fun describe(ref: ElementRef): String = describer.describe(ref)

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
        describer = ScoreDescriber(opened.score)
        _state.update {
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
            )
        }
    }

    /** The notice about an opened file's [EditorUiState.warnings], its details, and any error opening a file. */
    val notices = Notices()

    inner class Notices {
        fun showDetails() = _state.update { it.copy(warningDetails = true) }

        fun hideDetails() = _state.update { it.copy(warningDetails = false) }

        fun dismiss() = _state.update { it.copy(warningsNotice = false, warningDetails = false) }

        fun dismissError() = _state.update { it.copy(openError = null) }
    }

    fun setMode(mode: EditMode) = _state.update {
        it.copy(mode = mode, selection = emptySet(), status = if (mode == EditMode.ADD) ADD_COMING else "Edit mode")
    }

    fun toggleMode() = setMode(if (_state.value.mode == EditMode.ADD) EditMode.EDIT else EditMode.ADD)

    fun onTap(tap: ScoreTap) = _state.update { s ->
        when (s.mode) {
            EditMode.EDIT -> s.selecting(tap.hit?.ref, ::describe)

            // Placing notes, with a keyboard and accessibility-action cursor as well as touch, is Phase 3.
            EditMode.ADD -> s.copy(status = ADD_COMING)
        }
    }

    /** Moves the selection [delta] symbols along the reading order. */
    fun selectRelative(delta: Int) = _state.update { s ->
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

    fun selectFirst() = _state.update { s ->
        s.layout.navigationOrder.firstOrNull()?.let { s.selecting(it, ::describe) } ?: s
    }

    fun selectLast() = _state.update { s ->
        s.layout.navigationOrder.lastOrNull()?.let { s.selecting(it, ::describe) } ?: s
    }

    fun clearSelection() = _state.update { it.copy(selection = emptySet(), status = "Nothing selected") }

    /** Shown when a key only works in the other mode. */
    fun explainNeedsEditMode() = _state.update {
        it.copy(status = "Moving between symbols works in Edit mode. Press Control E to switch.")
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
