package org.soscore.app.editor

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.soscore.app.sample.SampleScore
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Clef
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
)

/**
 * Phase 0: shows the sample score and reports what a tap would do.
 * Edit mode selects what was tapped (or moved to with the keyboard); Add mode reports the pitch and measure
 * a new note would go to. Actual editing arrives in Phase 3.
 */
class EditorViewModel : ViewModel() {
    private val layouter = ScoreLayouter()
    private val initialScore = SampleScore.create()
    private val describer = ScoreDescriber(initialScore)

    private val _state = MutableStateFlow(EditorUiState(initialScore, layouter.layout(initialScore)))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Spoken description of [ref], for the status line and screen readers. */
    fun describe(ref: ElementRef): String = describer.describe(ref)

    fun setMode(mode: EditMode) = _state.update {
        it.copy(mode = mode, selection = emptySet(), status = "${mode.label} mode")
    }

    fun toggleMode() = setMode(if (_state.value.mode == EditMode.ADD) EditMode.EDIT else EditMode.ADD)

    fun onTap(tap: ScoreTap) = _state.update { s ->
        when (s.mode) {
            EditMode.EDIT -> select(s, tap.hit?.ref)
            EditMode.ADD -> s.copy(status = describeAddPosition(s, tap))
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
            else -> select(s, order[target])
        }
    }

    fun selectFirst() = _state.update { s -> s.layout.navigationOrder.firstOrNull()?.let { select(s, it) } ?: s }

    fun selectLast() = _state.update { s -> s.layout.navigationOrder.lastOrNull()?.let { select(s, it) } ?: s }

    fun clearSelection() = _state.update { it.copy(selection = emptySet(), status = "Nothing selected") }

    /** Shown when a key only works in the other mode. */
    fun explainNeedsEditMode() = _state.update {
        it.copy(status = "Moving between symbols works in Edit mode. Press Control E to switch.")
    }

    private fun select(s: EditorUiState, ref: ElementRef?): EditorUiState = if (ref == null) {
        s.copy(selection = emptySet(), status = "Nothing selected")
    } else {
        s.copy(selection = setOf(ref), status = "Selected ${describe(ref)}")
    }

    private fun describeAddPosition(s: EditorUiState, tap: ScoreTap): String {
        val page = s.layout.pages[tap.pageIndex]
        val system = page.systems.firstOrNull { tap.y in it.yOf(ADD_RANGE_TOP)..it.yOf(ADD_RANGE_BOTTOM) }
            ?: return "Tap on or near a staff to add a note"
        val slot = system.measures.firstOrNull { tap.x in it.left..it.right }
            ?: return "Tap inside a measure to add a note"
        val measures = s.score.parts.first().measures
        val index = measures.indexOfFirst { it.id == slot.measureId }
        val clef = measures.take(index + 1).lastOrNull { it.clef != null }?.clef ?: Clef.TREBLE
        val pitch = Descriptions.pitch(clef.pitchAt(system.staffStepAt(tap.y)))
        return "A note here would be $pitch, ${Descriptions.measure(index)}. Placing notes comes in Phase 3."
    }

    private companion object {
        /** Staff positions around a staff where an Add-mode tap counts as on that staff (four ledger lines). */
        const val ADD_RANGE_TOP = 16
        const val ADD_RANGE_BOTTOM = -8
    }
}
