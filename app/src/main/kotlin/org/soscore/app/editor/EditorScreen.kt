package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.soscore.editing.Edits
import org.soscore.editing.LengthEdits
import org.soscore.editing.MeasureCheck
import org.soscore.editing.NoteEdits
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreView
import org.soscore.render.ScoreViewState
import org.soscore.render.fit
import org.soscore.render.rememberScoreViewState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(modifier: Modifier = Modifier, viewModel: EditorViewModel = viewModel(), onClose: () -> Unit = {}) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val viewState = rememberScoreViewState()
    val scoreFocus = remember { FocusRequester() }
    val compact = LocalConfiguration.current.screenWidthDp < WIDE_DP
    // Shown in wide windows until it's hidden, and hidden in narrow ones until it's shown.
    val inspectorShown = state.inspector ?: !compact
    val notices = remember(viewModel) { NoticeActions.of(viewModel) }
    // The same actions every time, so the top bar is redrawn only when what it shows changes.
    val layout by rememberUpdatedState(state.layout)
    val topBarActions = remember(viewModel, viewState) { TopBarActions.of(viewModel, viewState) { layout } }

    // Start with keyboard focus on the score, so arrow keys work straight away.
    LaunchedEffect(Unit) { scoreFocus.requestFocus() }
    StopPlayingWhenLeft(viewModel.playback)
    val focusScore = rememberFocusScore(scoreFocus, away = state.awayFromScore)
    FitTheView(compact, state, viewState, viewModel.views::follow)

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
        bottomBar = { StatusLine(state.status.ifEmpty { defaultStatus(state.mode) }) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.opening) LinearProgressIndicator(Modifier.fillMaxWidth())
            ScoreNotices(state, notices)
            val paletteActions = remember(viewModel) { paletteActions(viewModel) }
            val inspectorActions = remember(viewModel) { inspectorActions(viewModel, focusScore) }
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
                    cursor = rememberScoreCursor(state, viewModel),
                    placing = if (state.mode == EditMode.ADD) viewModel.touch.placing else null,
                    dragging = if (editMode) viewModel.drags.dragging else null,
                    onMenu = viewModel.menus::openAt,
                    flagged = rememberFlagged(state),
                    ranging = if (editMode) viewModel.ranges.dragging else null,
                    playing = remember(state.score, state.playingMeasure) { playingRange(state) },
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(scoreFocus)
                        .onKeyEvent { event -> scoreKey(event, state, viewModel, viewState) },
                )
                state.menu?.let { ContextMenuView(it, viewModel.menus.items(it.ref), viewModel.menus::close) }
                state.lyricEntry?.let { LyricField(it, viewModel.lyrics, viewState, state.layout) }
            }
        }
    }
    EditorDialogs(state, notices, viewModel.signs)
    DocumentEffects(state.proceed, viewModel::open) { pick -> documentActions(viewModel, pick, onClose) }
}

/**
 * Shows the continuous view in a [compact] window and pages in a wider one, through [follow], until a view is chosen;
 * and fits a newly opened score, or one shown in the other view, to the screen, from its start.
 */
@Composable
private fun FitTheView(compact: Boolean, state: EditorUiState, viewState: ScoreViewState, follow: (Boolean) -> Unit) {
    val following by rememberUpdatedState(follow)
    LaunchedEffect(compact) { following(compact) }
    val lineScale = with(LocalDensity.current) { LINE_SCALE.toPx() }
    LaunchedEffect(state.document, state.continuous) {
        viewState.lineScale = lineScale.takeIf { state.continuous }
        if (state.document > 0 || state.continuous) viewState.fit(state.layout)
    }
}

/** How much of the window's height the status line may take. */
private const val STATUS_HEIGHT = 0.2f

/** The largest the continuous view's line is fitted to: a staff space of 9dp, a staff 36dp tall. */
private val LINE_SCALE = 9.dp

private const val SHORTCUTS_HINT = "Control slash lists the keyboard shortcuts."

/** What the status line says until something happens: how to start, in [mode]. */
private fun defaultStatus(mode: EditMode): String = when (mode) {
    EditMode.EDIT -> "Edit mode: tap a symbol, or use the arrow keys, to select it. $SHORTCUTS_HINT"
    EditMode.ADD -> "Add mode: tap a staff, or type A to G, to enter notes. $SHORTCUTS_HINT"
}

/**
 * Screen-wide shortcuts, wherever focus is: Control E switches mode, Control Z and Y undo and redo, Control O
 * opens a file, Control slash lists the shortcuts, Control Shift V switches between the page and continuous
 * views, Control L opens the lyrics field under the selected note, and Control Shift L reads the selection's verse.
 */
private fun handleScreenKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return false
    if (openSignPanel(event, viewModel)) return true
    when {
        event.key == Key.E -> viewModel.toggleMode()

        // Opening asks first whether to save unsaved changes; the picker shows once they're saved or let go.
        event.key == Key.O && !state.opening -> viewModel.documents.leave(Leaving.OPEN)

        event.key == Key.Slash -> viewModel.notices.showShortcuts()

        event.key == Key.V && event.isShiftPressed -> viewModel.views.toggle()

        event.key == Key.L && event.isShiftPressed -> viewModel.selector.readVerse()

        event.key == Key.L -> viewModel.lyrics.open()

        else -> return false
    }
    return true
}

/** One line describing the last action. Screen readers announce each new status, such as what was just selected. */
@Composable
private fun StatusLine(status: String) {
    // At most a fifth of the window's height, as at the largest font sizes a long status would crowd out the score:
    // beyond that it scrolls. Screen readers hear it all.
    val most = (LocalConfiguration.current.screenHeightDp * STATUS_HEIGHT).dp
    Surface(tonalElevation = 2.dp) {
        Text(
            text = status,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .heightIn(max = most)
                .verticalScroll(rememberScrollState())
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
            playKey(event, viewModel.playback) ||
                handleMenuKey(event, state, viewModel.menus, view) ||
                handleHairpinKey(event, state, viewModel.editing) ||
                handleRangeKey(event, state, viewModel) ||
                handleScoreKey(event, state, viewModel)
            )

/** Stops [playback] when SOScore goes into the background, and when the editor is left. */
@Composable
private fun StopPlayingWhenLeft(playback: Playback) {
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { playback.stop() }
    DisposableEffect(playback) { onDispose { playback.stop() } }
}

/**
 * `Space`, on the score, plays it from the cursor or selection, or stops it; `Shift+Space` plays it from the start.
 * Returns whether the key was used.
 */
private fun playKey(event: KeyEvent, playback: Playback): Boolean {
    val modified = event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
    if (event.key != Key.Spacebar || modified) return false
    if (event.isShiftPressed) playback.play(PlayStart.START) else playback.toggle()
    return true
}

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

        // Enter on a syllable opens the lyrics field on it, to change it.
        event.key == Key.Enter && state.selection.firstOrNull() is ElementRef.LyricRef -> viewModel.lyrics.open()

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
