package org.soscore.app.editor

import kotlinx.coroutines.flow.StateFlow
import org.soscore.editing.Edit
import org.soscore.editing.InputCursor
import org.soscore.editing.MeasureEdits
import org.soscore.editing.Ranges
import org.soscore.editing.Snapping
import org.soscore.layout.ElementRef
import org.soscore.model.Duration
import org.soscore.render.RangeDragging

/**
 * Selecting ranges of measures, in Edit mode: extending the selection from the keyboard, the whole score, from one
 * symbol to another, and by dragging across the page. And inserting, adding and deleting measures, at the selection
 * in Edit mode or the input cursor in Add mode.
 */
class RangeSelection internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val select: (Set<ElementRef>, String?) -> Unit,
    private val place: ((InputCursor?) -> Edit) -> Unit,
    private val describe: (ElementRef) -> String,
) {
    /** Extends the selection [measures] measures right (left if negative) and [staves] staves down (up). */
    fun extend(measures: Int, staves: Int) {
        val s = state.value
        val extended = Ranges.extended(s.score, s.selection, measures, staves)
        if (extended == null) {
            select(s.selection, "Select a note or rest first, then extend the selection from it.")
        } else {
            selected(extended)
        }
    }

    /** Selects the whole score. */
    fun all() = selected(Ranges.all(state.value.score))

    /** Selects the range from [from] to [to], as "Select from there to here" in a symbol's menu does. */
    fun between(from: Set<ElementRef>, to: ElementRef) {
        Ranges.between(state.value.score, from, setOf(to))?.let(::selected)
    }

    /** Selects [range], saying what it holds. */
    fun selected(range: Set<ElementRef>) {
        select(range, range.firstOrNull()?.let { "Selected ${describe(it)}" } ?: "Nothing selected")
    }

    /** Inserts measures before the selection, or the cursor's measure in Add mode. */
    fun insert() = place { at -> MeasureEdits.insert(at) }

    /** Adds a measure at the end. */
    fun append() = place { MeasureEdits.append }

    /** Deletes the selected measures, or the cursor's measure in Add mode. */
    fun delete() = place { at -> MeasureEdits.delete(at) }

    /** For the view: dragging across the page selects the measures and staves it crosses; the end says which. */
    val dragging = RangeDragging(
        select = { from, to ->
            val s = state.value
            val a = Snapping.at(s.score, s.layout, from.first, from.second, from.third, Duration.QUARTER)?.cursor
            val b = Snapping.at(s.score, s.layout, to.first, to.second, to.third, Duration.QUARTER)?.cursor
            if (a != null && b != null) select(Ranges.between(s.score, a, b), null)
        },
        finish = { state.value.selection.firstOrNull()?.let { selected(state.value.selection) } },
    )
}
