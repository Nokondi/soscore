package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.soscore.layout.Descriptions
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreViewState
import org.soscore.render.fit

/** What the top bar's buttons do. */
internal class TopBarActions(
    val file: FileActions,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val setMode: (EditMode) -> Unit,
    val shortcuts: () -> Unit,
    val zoomIn: () -> Unit,
    val zoomOut: () -> Unit,
    /** Fits the page width, or in the continuous view the line's height. */
    val fit: () -> Unit,
    val toggleView: () -> Unit,
    val inspector: (shown: Boolean) -> Unit,
    /** Plays the score, or stops it. */
    val play: () -> Unit = {},
) {
    companion object {
        /** The actions on [viewModel] and [viewState], fitting the [layout] shown at the time. */
        fun of(viewModel: EditorViewModel, viewState: ScoreViewState, layout: () -> ScoreLayout) = TopBarActions(
            file = FileActions(
                newScore = { viewModel.starting.open() },
                open = { viewModel.documents.leave(Leaving.OPEN) },
                save = viewModel.saving::save,
                saveAs = { viewModel.saving.saveAs() },
                export = { viewModel.saving.saveAs(compressed = true) },
                exportMidi = viewModel.midiExport::ask,
                playFromStart = { viewModel.playback.play(PlayStart.START) },
            ),
            undo = viewModel.editing::undo,
            redo = viewModel.editing::redo,
            play = viewModel.playback::toggle,
            setMode = viewModel::setMode,
            shortcuts = viewModel.notices::showShortcuts,
            zoomIn = viewState::zoomIn,
            zoomOut = viewState::zoomOut,
            fit = { viewState.fit(layout()) },
            toggleView = viewModel.views::toggle,
            inspector = viewModel.notices::toggleInspector,
        )
    }
}

/** What the top bar shows, so it's redrawn only when that changes, not on every selection or status change. */
internal data class TopBarState(
    val title: String,
    /** Whether the score has changes since it was saved: shown with a mark, and said in words. */
    val unsaved: Boolean,
    /** Whether a file is being opened or saved, when the File menu waits. */
    val opening: Boolean,
    val undoName: String?,
    val redoName: String?,
    val mode: EditMode,
    /** What a tap in Add mode places: "Quarter notes", "Eighth rests", or the sign chosen in the palette, "Forte". */
    val entryLength: String,
    /** Whether the continuous view is shown, rather than pages. */
    val continuous: Boolean,
    /** Whether the score is playing. */
    val playing: Boolean = false,
) {
    companion object {
        fun of(state: EditorUiState) = TopBarState(
            state.title,
            state.unsaved,
            state.opening || state.saving,
            state.undoName,
            state.redoName,
            state.mode,
            entryName(state),
            state.continuous,
            state.playing,
        )
    }
}

/** What a tap in Add mode places, in words: the sign chosen in the palette, or the notes' or rests' length. */
internal fun entryName(state: EditorUiState): String = state.armed?.name?.replaceFirstChar(Char::uppercase)
    ?: (lengthName(state.inputDuration).replaceFirstChar(Char::uppercase) + if (state.inputRest) " rests" else " notes")

/** The widest the top bar's [TopBarState.entryLength] grows, so a long tempo or key name doesn't crowd the buttons. */
private val ENTRY_WIDTH = 240.dp

/**
 * The editor's top bar: the title, the File menu, undo and redo, Add and Edit mode, and the view's buttons. When they
 * wouldn't all fit beside the title, as on a smaller tablet or at the largest font sizes, it keeps the title, undo
 * and redo, Add and Edit mode, and a "More options" menu of the File menu's items and the view's buttons. In a
 * window narrow enough for the palette to go across the bottom, as on a phone, Add and Edit mode go there too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorTopBar(state: TopBarState, actions: TopBarActions, inspector: Boolean) {
    // Counting the room larger text takes.
    val configuration = LocalConfiguration.current
    val full = configuration.screenWidthDp >= BAR_DP * configuration.fontScale
    // The palette shows Add and Edit mode when it goes across the bottom; beside the score, it doesn't.
    val toggle = configuration.screenWidthDp >= WIDE_DP
    TopAppBar(
        title = {
            // A dot marks unsaved changes; screen readers hear them in words.
            Text(
                if (state.unsaved) "${state.title} •" else state.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics {
                    contentDescription = if (state.unsaved) "${state.title}, unsaved changes" else state.title
                },
            )
        },
        actions = {
            if (full) FileMenu(actions.file, busy = state.opening)
            // Named with the edit they'd undo or redo, so screen-reader users know what will change.
            val undo = state.undoName?.let { "Undo ${it.lowercase()}" } ?: "Undo"
            TextSymbolButton("↶", undo, actions.undo, enabled = state.undoName != null)
            val redo = state.redoName?.let { "Redo ${it.lowercase()}" } ?: "Redo"
            TextSymbolButton("↷", redo, actions.redo, enabled = state.redoName != null)
            // Beside Add and Edit at the bottom on a phone, with the palette.
            if (toggle) PlayButton(state.playing, actions.play)
            // The length Add mode enters, shown in words while it's in use; on a phone the status line says it.
            if (state.mode == EditMode.ADD && full) {
                Text(
                    state.entryLength,
                    Modifier
                        .padding(horizontal = 8.dp)
                        .widthIn(max = ENTRY_WIDTH)
                        .semantics { contentDescription = Descriptions.spoken(state.entryLength) },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (full) {
                ModeToggle(state.mode, actions.setMode)
                ViewButtons(state, actions, inspector)
            } else {
                if (toggle) ModeToggle(state.mode, actions.setMode)
                MoreMenu(state, actions, inspector)
            }
        },
    )
}

/** Zoom, fit, the view, the inspector and the shortcuts, as buttons in the top bar of a wide window. */
@Composable
private fun ViewButtons(state: TopBarState, actions: TopBarActions, inspector: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextSymbolButton("−", "Zoom out", actions.zoomOut)
        TextSymbolButton("+", "Zoom in", actions.zoomIn)
        TextButton(onClick = actions.fit) { Text(fitName(state.continuous)) }
        TextButton(onClick = actions.toggleView) { Text(viewName(state.continuous)) }
        TextButton(onClick = { actions.inspector(inspector) }) { Text(inspectorName(inspector)) }
        TextButton(onClick = actions.shortcuts) { Text("Shortcuts") }
    }
}

/** The File menu's items and [ViewButtons], in one menu, for narrow windows. */
@Composable
private fun MoreMenu(state: TopBarState, actions: TopBarActions, inspector: Boolean) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextSymbolButton("⋮", "More options", { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            FileItems(actions.file, busy = state.opening) { open = false }
            HorizontalDivider()
            val item = @Composable { name: String, action: () -> Unit ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
            item("Zoom in", actions.zoomIn)
            item("Zoom out", actions.zoomOut)
            item(fitName(state.continuous), actions.fit)
            item(viewName(state.continuous), actions.toggleView)
            item(inspectorName(inspector)) { actions.inspector(inspector) }
            item("Keyboard shortcuts", actions.shortcuts)
        }
    }
}

/**
 * Window widths, in dp, from which the top bar shows its buttons rather than a menu of them: the width at which
 * they fit, at the usual font size.
 */
private const val BAR_DP = 1280

private fun fitName(continuous: Boolean) = if (continuous) "Fit height" else "Fit width"

/** The view the button switches to. */
private fun viewName(continuous: Boolean) = if (continuous) "Page view" else "Continuous view"

private fun inspectorName(shown: Boolean) = if (shown) "Hide inspector" else "Show inspector"

/** A compact button showing a symbol, with a spoken name for screen readers. */
@Composable
private fun TextSymbolButton(symbol: String, name: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = name }) {
        Text(symbol, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics {})
    }
}

/** Add and Edit mode, as a pair of buttons, one of them chosen: in the top bar, or at the start of the palette. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModeToggle(mode: EditMode, onChange: (EditMode) -> Unit, modifier: Modifier = Modifier) {
    val modes = EditMode.entries
    SingleChoiceSegmentedButtonRow(modifier.padding(horizontal = 8.dp)) {
        modes.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onChange(m) },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size),
            ) { Text(m.label) }
        }
    }
}
