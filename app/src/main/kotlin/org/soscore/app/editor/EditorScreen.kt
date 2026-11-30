package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.soscore.layout.Descriptions
import org.soscore.render.ScoreView
import org.soscore.render.rememberScoreViewState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(modifier: Modifier = Modifier, viewModel: EditorViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val viewState = rememberScoreViewState()
    val scoreFocus = remember { FocusRequester() }

    // Start with keyboard focus on the score, so arrow keys work straight away.
    LaunchedEffect(Unit) { scoreFocus.requestFocus() }

    Scaffold(
        modifier = modifier.onPreviewKeyEvent { event ->
            // Screen-wide shortcuts, wherever focus is.
            val toggle = event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.E
            if (toggle) viewModel.toggleMode()
            toggle
        },
        topBar = {
            TopAppBar(
                title = { Text(state.score.metadata.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    ModeToggle(state.mode, viewModel::setMode)
                    TextSymbolButton("−", "Zoom out", viewState::zoomOut)
                    TextSymbolButton("+", "Zoom in", viewState::zoomIn)
                    TextButton(onClick = { viewState.fitWidth(state.layout) }) { Text("Fit width") }
                },
            )
        },
        bottomBar = {
            StatusLine(
                state.status.ifEmpty {
                    when (state.mode) {
                        EditMode.EDIT -> "Edit mode: tap a symbol, or use the arrow keys, to select it"
                        EditMode.ADD -> EditorViewModel.ADD_COMING
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ScoreView(
                layout = state.layout,
                describe = viewModel::describe,
                state = viewState,
                selection = state.selection,
                onTap = viewModel::onTap,
                modifier = Modifier
                    .fillMaxSize()
                    .focusRequester(scoreFocus)
                    .onKeyEvent { event ->
                        event.type == KeyEventType.KeyDown && handleScoreKey(event, state, viewModel)
                    },
            )
        }
    }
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
private fun handleScoreKey(event: KeyEvent, state: EditorUiState, viewModel: EditorViewModel): Boolean {
    if (event.isCtrlPressed || event.isAltPressed) return false
    val navigation = event.key in setOf(Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd)
    if (navigation && state.mode != EditMode.EDIT) {
        viewModel.explainNeedsEditMode()
        return true
    }
    when {
        event.key == Key.DirectionRight -> viewModel.selectRelative(1)
        event.key == Key.DirectionLeft -> viewModel.selectRelative(-1)
        event.key == Key.MoveHome -> viewModel.selectFirst()
        event.key == Key.MoveEnd -> viewModel.selectLast()
        event.key == Key.Escape && state.selection.isNotEmpty() -> viewModel.clearSelection()
        else -> return false
    }
    return true
}

/** A compact button showing a symbol, with a spoken name for screen readers. */
@Composable
private fun TextSymbolButton(symbol: String, name: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = name }) {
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
