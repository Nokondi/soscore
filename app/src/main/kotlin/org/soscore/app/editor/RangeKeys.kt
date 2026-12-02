package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key

/**
 * Keys for ranges and measures. In Edit mode, `Shift` with the arrows extends the selection by measures (left and
 * right) and staves (up and down), and `Ctrl+A` selects everything. In both modes, `Insert` inserts measures before
 * the selection or the cursor's measure, `Ctrl+B` adds one at the end, and `Ctrl+Delete` or `Ctrl+Backspace`
 * deletes the selected measures, or the cursor's. Returns whether the key was used.
 */
internal fun handleRangeKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean =
    !event.isAltPressed && (selectKey(event, state, viewModel) || measureKey(event, viewModel.ranges))

/** `Shift` with the arrows, and `Ctrl+A`: selecting ranges, in Edit mode. */
private fun selectKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    val ctrl = event.isCtrlPressed
    val extend = RANGE_KEYS[event.key]?.takeIf { event.isShiftPressed && !ctrl }
    val all = ctrl && event.key == Key.A
    val edit = state.mode == EditMode.EDIT
    when {
        extend != null && edit -> viewModel.ranges.extend(extend.first, extend.second)
        all && edit -> viewModel.ranges.all()
        extend != null || all -> viewModel.explainNeedsEditMode("Selecting a range")
        else -> return false
    }
    return true
}

/** `Insert`, `Ctrl+B` and `Ctrl+Delete`: inserting, adding and deleting measures. */
private fun measureKey(event: KeyEvent, ranges: RangeSelection): Boolean {
    val ctrl = event.isCtrlPressed
    when {
        event.key == Key.Insert && !ctrl -> ranges.insert()
        ctrl && event.key == Key.B -> ranges.append()
        ctrl && (event.key == Key.Delete || event.key == Key.Backspace) -> ranges.delete()
        else -> return false
    }
    return true
}

/** `Shift` with these keys extends the selection: (measures, staves). */
private val RANGE_KEYS = mapOf(
    Key.DirectionLeft to (-1 to 0),
    Key.DirectionRight to (1 to 0),
    Key.DirectionUp to (0 to -1),
    Key.DirectionDown to (0 to 1),
)
