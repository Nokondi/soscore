package org.soscore.app.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import org.soscore.editing.ChordEdits
import org.soscore.layout.ElementRef
import org.soscore.render.ScoreViewState

/**
 * Control L opens the lyrics field, Control Shift L reads the selection's verse, and Control K opens the chord symbols
 * field. Returns whether the key was used.
 */
internal fun entryKey(event: KeyEvent, viewModel: EditorViewModel): Boolean {
    when {
        event.key == Key.L && event.isShiftPressed -> viewModel.selector.readVerse()
        event.key == Key.L -> viewModel.lyrics.open()
        event.key == Key.K && !event.isShiftPressed -> viewModel.chords.open()
        else -> return false
    }
    return true
}

/** The lyrics or chord symbols field, while one is open, over the score [viewState] shows. */
@Composable
internal fun EntryFields(
    state: EditorUiState,
    lyrics: LyricsEntering,
    chords: ChordsEntering,
    viewState: ScoreViewState,
) {
    state.lyricEntry?.let { LyricField(it, lyrics, viewState, state.layout) }
    state.chordEntry?.let { ChordField(it, chords, viewState, state.layout) }
}

/** Whether Enter opens a field on the selection: a syllable's lyrics field, or a chord symbol's ([openField]). */
internal fun hasField(state: EditorUiState): Boolean {
    val ref = state.selection.firstOrNull() ?: return false
    return ref is ElementRef.LyricRef || ChordEdits.chordOf(state.score, ref) != null
}

/** Enter on a syllable opens the lyrics field on it, and on a chord symbol the chord symbols field, to change it. */
internal fun openField(state: EditorUiState, viewModel: EditorViewModel) {
    if (state.selection.firstOrNull() is ElementRef.LyricRef) viewModel.lyrics.open() else viewModel.chords.open()
}
