package org.soscore.app.editor

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.soscore.app.sample.SampleScore
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Clef
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.render.ScoreTap

/** The two editing modes from the plan. */
enum class EditMode { ADD, EDIT }

data class EditorUiState(
    val score: Score,
    val layout: ScoreLayout,
    val mode: EditMode = EditMode.EDIT,
    val selection: Set<ElementRef> = emptySet(),
    /** One line describing the last tap, shown at the bottom of the screen. */
    val status: String = "",
)

/**
 * Phase 0: shows the sample score and reports what a tap would do.
 * Edit mode selects what was tapped; Add mode reports the pitch and measure a new note would go to.
 * Actual editing arrives in Phase 3.
 */
class EditorViewModel : ViewModel() {
    private val layouter = ScoreLayouter()

    private val _state = MutableStateFlow(SampleScore.create().let { EditorUiState(it, layouter.layout(it)) })
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    fun setMode(mode: EditMode) = _state.update { it.copy(mode = mode, selection = emptySet(), status = "") }

    fun onTap(tap: ScoreTap) = _state.update { s ->
        when (s.mode) {
            EditMode.EDIT -> {
                val ref = tap.hit?.ref
                s.copy(selection = setOfNotNull(ref), status = ref?.let { describe(s.score, it) } ?: "")
            }

            EditMode.ADD -> s.copy(status = describeAddPosition(s, tap))
        }
    }

    private fun describe(score: Score, ref: ElementRef): String = when (ref) {
        is ElementRef.NoteRef -> describeNote(score, ref)
        is ElementRef.EventRef -> describeRest(score, ref)
        is ElementRef.AttributeRef -> describeAttribute(score, ref)
    }

    private fun describeNote(score: Score, ref: ElementRef.NoteRef): String {
        val (index, event) = findEvent(score, ref.eventId) ?: return ""
        val notes = (event as NoteEvent).notes
        val chord = if (notes.size > 1) " (chord note ${ref.noteIndex + 1} of ${notes.size})" else ""
        return "Note ${notes[ref.noteIndex].pitch}, ${durationName(event)}$chord, measure ${index + 1}"
    }

    private fun describeRest(score: Score, ref: ElementRef.EventRef): String {
        val (index, event) = findEvent(score, ref.eventId) ?: return ""
        return "Rest, ${durationName(event)}, measure ${index + 1}"
    }

    private fun describeAttribute(score: Score, ref: ElementRef.AttributeRef): String {
        val measures = score.parts.first().measures
        val index = measures.indexOfFirst { it.id == ref.measureId }
        val m = measures[index]
        val what = when (ref.kind) {
            AttributeKind.CLEF -> "Clef: ${m.clef?.name?.lowercase()}"
            AttributeKind.KEY -> "Key signature: ${m.key?.fifths} fifths"
            AttributeKind.TIME -> "Time signature: ${m.time?.beats}/${m.time?.beatType}"
        }
        return "$what, set in measure ${index + 1}"
    }

    private fun describeAddPosition(s: EditorUiState, tap: ScoreTap): String {
        val page = s.layout.pages[tap.pageIndex]
        val system = page.systems.firstOrNull { tap.y in (it.staffTop - 4f)..(it.staffTop + 8f) }
            ?: return "Tap on or near a staff to add a note"
        val slot = system.measures.firstOrNull { tap.x in it.left..it.right }
            ?: return "Tap inside a measure to add a note"
        val measures = s.score.parts.first().measures
        val index = measures.indexOfFirst { it.id == slot.measureId }
        val clef = measures.take(index + 1).lastOrNull { it.clef != null }?.clef ?: Clef.TREBLE
        val pitch = clef.pitchAt(system.staffStepAt(tap.y))
        return "Add mode: a note here would be $pitch in measure ${index + 1} (placing notes comes in Phase 3)"
    }

    private fun findEvent(score: Score, id: org.soscore.model.ElementId) =
        score.parts.first().measures.withIndex().firstNotNullOfOrNull { (i, m) ->
            m.events.firstOrNull { it.id == id }?.let { i to it }
        }

    private fun durationName(event: org.soscore.model.Event): String {
        val base = event.duration.value.name.lowercase().replace('_', '-')
        return when (event.duration.dots) {
            1 -> "dotted $base"
            2 -> "double-dotted $base"
            else -> base
        }
    }
}
