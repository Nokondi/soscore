package org.soscore.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.soscore.app.files.ScoreFile
import org.soscore.app.newscore.NewScoreDialog
import org.soscore.editing.MeasureCheck
import org.soscore.editing.MeasureProblem
import org.soscore.editing.NewScore
import org.soscore.layout.ElementRef
import org.soscore.model.Score

/**
 * Says, above the score, that some measures are too short or too long for their time signature, as imported files
 * can be, with buttons to list them and to hide the notice. It's a live region, so screen readers hear when the
 * count changes. The measures are outlined in red dashes on the page too.
 */
@Composable
internal fun MeasureWarningsNotice(count: Int, onShow: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
            Text(
                warningsText(count),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShow) { Text("Show measures") }
                TextButton(onClick = onHide) { Text("Hide") }
            }
        }
    }
}

/** "2 measures are too short or too long for their time signature." */
internal fun warningsText(count: Int): String = if (count == 1) {
    "1 measure is too short or too long for its time signature."
} else {
    "$count measures are too short or too long for their time signature."
}

/** Lists the [problems], each with a button that selects its measure, so it can be seen and fixed. */
@Composable
internal fun MeasureWarningsDialog(
    score: Score,
    problems: List<MeasureProblem>,
    onSelect: (MeasureProblem) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Measures too short or too long") },
        text = {
            LazyColumn(Modifier.heightIn(max = LIST_HEIGHT.dp)) {
                items(problems) { problem ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val what = MeasureCheck.describe(score, problem)
                        Text(what, Modifier.weight(1f).padding(vertical = 6.dp))
                        TextButton(
                            onClick = { onSelect(problem) },
                            // Each button says which measure it selects, as a list of "Select" alone would not.
                            modifier = Modifier.semantics {
                                contentDescription =
                                    "Select ${what.substringBefore(", is")}"
                            },
                        ) { Text("Select") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** The most the list takes, in dp, before it scrolls. */
private const val LIST_HEIGHT = 400

/** The notices above the score: content the opened file has that can't be shown, and measures too short or long. */
@Composable
internal fun ScoreNotices(state: EditorUiState, notices: NoticeActions, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (state.warningsNotice) WarningsNotice(state.warnings.size, notices.showDetails, notices.dismiss)
        if (state.measureProblems.isNotEmpty() && !state.measureNoticeHidden) {
            MeasureWarningsNotice(state.measureProblems.size, notices.showMeasures, notices.hideMeasureNotice)
        }
    }
}

/** The editor's dialogs, each while it's open. */
@Composable
internal fun EditorDialogs(state: EditorUiState, notices: NoticeActions, signs: SignPlacing) {
    if (state.warningDetails) WarningDetails(state.warnings, notices.hideDetails)
    state.openError?.let { OpenErrorDialog(it, notices.dismissError) }
    if (state.shortcuts) ShortcutsDialog(notices.hideShortcuts)
    state.signDialog?.let { SignDialog(it, state.signDialogValues, signs::placeFromDialog, signs::closeDialog) }
    if (state.measureList) {
        MeasureWarningsDialog(state.score, state.measureProblems, notices.selectProblem, notices.hideMeasures)
    }
    if (state.choosingNew) NewScoreDialog(notices.createScore, notices.cancelNew)
    state.askSave?.let { leaving ->
        val name = state.fileName ?: EditorViewModel.UNTITLED
        SaveChangesDialog(name, leaving, notices.saveThenLeave, notices.leaveWithoutSaving, notices.stay)
    }
    SaveAsPicker(state.saveAs, notices.saveTo, notices.cancelSave)
    MidiExportPicker(state.exportMidi, notices.exportMidiTo, notices.cancelMidi)
    if (state.confirmOverwrite) {
        ConfirmOverwriteDialog(state.fileName ?: "the file", notices.saveCopy, notices.saveOver, notices.cancelSave)
    }
}

/** What the notices and dialogs do, as plain functions, so composables don't hold the view model's inner classes. */
internal class NoticeActions(
    val showDetails: () -> Unit,
    val dismiss: () -> Unit,
    val hideDetails: () -> Unit,
    val dismissError: () -> Unit,
    val hideShortcuts: () -> Unit,
    val showMeasures: () -> Unit,
    val hideMeasures: () -> Unit,
    val hideMeasureNotice: () -> Unit,
    val selectProblem: (MeasureProblem) -> Unit,
    val saveThenLeave: () -> Unit = {},
    val leaveWithoutSaving: () -> Unit = {},
    val stay: () -> Unit = {},
    val saveCopy: () -> Unit = {},
    val saveOver: () -> Unit = {},
    val cancelSave: () -> Unit = {},
    val saveTo: (ScoreFile) -> Unit = {},
    val createScore: (NewScore) -> Unit = {},
    val cancelNew: () -> Unit = {},
    val exportMidiTo: (ScoreFile) -> Unit = {},
    val cancelMidi: () -> Unit = {},
) {
    companion object {
        fun of(viewModel: EditorViewModel, n: EditorViewModel.Notices = viewModel.notices) = NoticeActions(
            n::showDetails,
            n::dismiss,
            n::hideDetails,
            n::dismissError,
            n::hideShortcuts,
            n::showMeasures,
            n::hideMeasures,
            n::hideMeasureNotice,
            n::selectProblem,
            viewModel.documents::saveThenLeave,
            viewModel.documents::leaveWithoutSaving,
            viewModel.documents::stay,
            { viewModel.saving.saveAs() },
            viewModel.saving::saveOver,
            viewModel.saving::cancelSaveAs,
            viewModel.saving::saveTo,
            viewModel.starting::create,
            viewModel.starting::cancel,
            viewModel.midiExport::exportTo,
            viewModel.midiExport::cancel,
        )
    }
}

/** The measures to outline as too short or too long, worked out again only when the score changes. */
@Composable
internal fun rememberFlagged(state: EditorUiState): List<ElementRef.RangeRef> =
    remember(state.score, state.measureProblems) { state.measureProblems.map { MeasureCheck.ref(state.score, it) } }
