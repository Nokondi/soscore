package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.soscore.editing.Edits
import org.soscore.editing.LengthEdits
import org.soscore.editing.MeasureCheck
import org.soscore.editing.NoteEdits
import org.soscore.layout.Descriptions
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreView
import org.soscore.render.ScoreViewState
import org.soscore.render.rememberScoreViewState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(modifier: Modifier = Modifier, viewModel: EditorViewModel = viewModel(), onClose: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val viewState = rememberScoreViewState()
    val scoreFocus = remember { FocusRequester() }
    // Shown in wide windows until it's hidden, and hidden in narrow ones until it's shown.
    val inspectorShown = state.inspector ?: (LocalConfiguration.current.screenWidthDp >= WIDE_DP)
    val notices = remember(viewModel) { NoticeActions.of(viewModel) }

    // The same actions every time, so the top bar is redrawn only when what it shows changes.
    val layout by rememberUpdatedState(state.layout)
    val topBarActions = remember(viewModel, viewState) {
        TopBarActions.of(viewModel, viewState) { layout }
    }

    // Start with keyboard focus on the score, so arrow keys work straight away.
    LaunchedEffect(Unit) { scoreFocus.requestFocus() }
    FocusScoreAfterSigns(state.signPanel != null || state.signDialog != null, scoreFocus)
    // A newly opened score starts fitted to the screen, at its first page.
    LaunchedEffect(state.document) { if (state.document > 0) viewState.fitWidth(state.layout) }

    Scaffold(
        modifier = modifier
            .onPreviewKeyEvent { event ->
                inspectorKey(event, inspectorShown, viewModel.notices::toggleInspector) ||
                    fileKey(event, topBarActions.file) ||
                    handleScreenKey(event, state, viewModel)
            }
            // After the focused control: a text field keeps its own undo and clipboard keys.
            .onKeyEvent { event -> handleEditingKey(event, viewModel) },
        topBar = { EditorTopBar(TopBarState.of(state), topBarActions, inspectorShown) },
        bottomBar = {
            StatusLine(state.status.ifEmpty { defaultStatus(state.mode) })
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
            ScoreNotices(state, notices)
            val paletteActions = remember(viewModel) { paletteActions(viewModel) }
            val inspectorActions = remember(viewModel) { inspectorActions(viewModel) }
            val inspectorModel = rememberInspectorModel(state, viewModel::describe)
            val inspector = inspectorSlot(inspectorShown, inspectorModel, inspectorActions)
            WithPalette(state, paletteActions, Modifier.weight(1f), inspector) {
                val editMode = state.mode == EditMode.EDIT
                ScoreView(
                    layout = state.layout,
                    describe = viewModel::describe,
                    state = viewState,
                    selection = state.selection,
                    onTap = viewModel::onTap,
                    actions = viewModel.editing::actionsFor,
                    cursor = remember(state.mode, state.score, state.cursor) { state.scoreCursor(viewModel.entering) },
                    placing = if (state.mode == EditMode.ADD) viewModel.touch.placing else null,
                    dragging = if (editMode) viewModel.drags.dragging else null,
                    onMenu = viewModel.menus::openAt,
                    flagged = rememberFlagged(state),
                    ranging = if (editMode) viewModel.ranges.dragging else null,
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(scoreFocus)
                        .onKeyEvent { event -> scoreKey(event, state, viewModel, viewState) },
                )
                state.menu?.let { ContextMenuView(it, viewModel.menus.items(it.ref), viewModel.menus::close) }
            }
        }
    }
    EditorDialogs(state, notices, viewModel.signs)
    DocumentEffects(state.proceed, viewModel::open) { pick -> documentActions(viewModel, pick, onClose) }
}

private const val SHORTCUTS_HINT = "Control slash lists the keyboard shortcuts."

/** What the status line says until something happens: how to start, in [mode]. */
private fun defaultStatus(mode: EditMode): String = when (mode) {
    EditMode.EDIT -> "Edit mode: tap a symbol, or use the arrow keys, to select it. $SHORTCUTS_HINT"
    EditMode.ADD -> "Add mode: tap a staff, or type A to G, to enter notes. $SHORTCUTS_HINT"
}

/** What the top bar's buttons do. */
private class TopBarActions(
    val file: FileActions,
    val undo: () -> Unit,
    val redo: () -> Unit,
    val setMode: (EditMode) -> Unit,
    val shortcuts: () -> Unit,
    val zoomIn: () -> Unit,
    val zoomOut: () -> Unit,
    val fitWidth: () -> Unit,
    val inspector: (shown: Boolean) -> Unit,
) {
    companion object {
        /** The actions on [viewModel] and [viewState], fitting the width of the [layout] shown at the time. */
        fun of(viewModel: EditorViewModel, viewState: ScoreViewState, layout: () -> ScoreLayout) = TopBarActions(
            file = FileActions(
                newScore = { viewModel.documents.newScore() },
                open = { viewModel.documents.leave(Leaving.OPEN) },
                save = viewModel.saving::save,
                saveAs = { viewModel.saving.saveAs() },
                export = { viewModel.saving.saveAs(compressed = true) },
            ),
            undo = viewModel.editing::undo,
            redo = viewModel.editing::redo,
            setMode = viewModel::setMode,
            shortcuts = viewModel.notices::showShortcuts,
            zoomIn = viewState::zoomIn,
            zoomOut = viewState::zoomOut,
            fitWidth = { viewState.fitWidth(layout()) },
            inspector = viewModel.notices::toggleInspector,
        )
    }
}

/** What the top bar shows, so it's redrawn only when that changes, not on every selection or status change. */
private data class TopBarState(
    val title: String,
    /** Whether the score has changes since it was saved: shown with a mark, and said in words. */
    val unsaved: Boolean,
    /** Whether a file is being opened or saved, when the File menu waits. */
    val opening: Boolean,
    val undoName: String?,
    val redoName: String?,
    val mode: EditMode,
    /** "Quarter notes": how long the notes Add mode enters are. */
    val entryLength: String,
) {
    companion object {
        fun of(state: EditorUiState) = TopBarState(
            state.title,
            state.unsaved,
            state.opening || state.saving,
            state.undoName,
            state.redoName,
            state.mode,
            lengthName(state.inputDuration).replaceFirstChar(Char::uppercase) + " notes",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(state: TopBarState, actions: TopBarActions, inspector: Boolean) {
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
            FileMenu(actions.file, busy = state.opening)
            // Named with the edit they'd undo or redo, so screen-reader users know what will change.
            val undo = state.undoName?.let { "Undo ${it.lowercase()}" } ?: "Undo"
            TextSymbolButton("↶", undo, actions.undo, enabled = state.undoName != null)
            val redo = state.redoName?.let { "Redo ${it.lowercase()}" } ?: "Redo"
            TextSymbolButton("↷", redo, actions.redo, enabled = state.redoName != null)
            // The length Add mode enters, shown in words while it's in use.
            if (state.mode == EditMode.ADD) Text(state.entryLength, Modifier.padding(horizontal = 8.dp))
            ModeToggle(state.mode, actions.setMode)
            TextSymbolButton("−", "Zoom out", actions.zoomOut)
            TextSymbolButton("+", "Zoom in", actions.zoomIn)
            TextButton(onClick = actions.fitWidth) { Text("Fit width") }
            TextButton(onClick = { actions.inspector(inspector) }) {
                Text(if (inspector) "Hide inspector" else "Show inspector")
            }
            TextButton(onClick = actions.shortcuts) { Text("Shortcuts") }
        },
    )
}

/**
 * Screen-wide shortcuts, wherever focus is: Control E switches mode, Control Z and Y undo and redo, Control O
 * opens a file, and Control slash lists the shortcuts.
 */
private fun handleScreenKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return false
    if (openSignPanel(event, viewModel)) return true
    when {
        event.key == Key.E -> viewModel.toggleMode()

        // Opening asks first whether to save unsaved changes; the picker shows once they're saved or let go.
        event.key == Key.O && !state.opening -> viewModel.documents.leave(Leaving.OPEN)

        event.key == Key.Slash -> viewModel.notices.showShortcuts()

        else -> return false
    }
    return true
}

/** One line describing the last action. Screen readers announce each new status, such as what was just selected. */
@Composable
private fun StatusLine(status: String) {
    Surface(tonalElevation = 2.dp) {
        Text(
            text = status,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .semantics {
                    liveRegion = LiveRegionMode.Polite
                    // Adds an invisible mark after the note "A" so it isn't heard as the word "a".
                    contentDescription = Descriptions.spoken(status)
                },
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Keys handled while the score has focus. Returns whether the key was used. */
private fun handleScoreKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean = when {
    state.mode == EditMode.ADD ->
        handleAddKey(event, viewModel) ||
            (!event.isAltPressed && handleEditKey(event, state, viewModel))

    else ->
        !event.isAltPressed &&
            (handleSelectionKey(event, state, viewModel) || handleEditKey(event, state, viewModel))
}

/** The keys the score takes while it has focus: the menu, ranges and measures, then the mode's own. */
private fun scoreKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel, view: ScoreViewState): Boolean =
    event.type == KeyEventType.KeyDown &&
        (
            handleMenuKey(event, state, viewModel.menus, view) ||
                handleRangeKey(event, state, viewModel) ||
                handleScoreKey(event, state, viewModel)
            )

/** Arrow keys, Home and End move the selection through the score in reading order; Escape clears it. */
private fun handleSelectionKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    if (event.isCtrlPressed) return false
    val navigation = event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd)
    if (navigation && state.mode != EditMode.EDIT) {
        viewModel.explainNeedsEditMode("Moving between symbols")
        return true
    }
    when {
        event.key == Key.DirectionRight -> viewModel.selector.move(1)
        event.key == Key.DirectionLeft -> viewModel.selector.move(-1)
        event.key == Key.MoveHome -> viewModel.selector.first()
        event.key == Key.MoveEnd -> viewModel.selector.last()
        event.key == Key.Escape && state.selection.isNotEmpty() -> viewModel.selector.clear()
        else -> return false
    }
    return true
}

/** The edit keys ([editFor]), in Edit mode. */
private fun handleEditKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    val choice = editFor(event) ?: return false
    if (state.mode ==
        EditMode.EDIT
    ) {
        viewModel.editing.chosen(choice)
    } else {
        viewModel.explainNeedsEditMode("Changing notes")
    }
    return true
}

/** A compact button showing a symbol, with a spoken name for screen readers. */
@Composable
private fun TextSymbolButton(symbol: String, name: String, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.semantics { contentDescription = name }) {
        Text(symbol, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics {})
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeToggle(mode: EditMode, onChange: (EditMode) -> Unit) {
    val modes = EditMode.entries
    SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 8.dp)) {
        modes.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onChange(m) },
                shape = SegmentedButtonDefaults.itemShape(i, modes.size),
            ) { Text(m.label) }
        }
    }
}
