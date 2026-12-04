package org.soscore.app.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.files.ScoreFile
import org.soscore.playback.MidiFiles

/**
 * Exporting the score as a Standard MIDI File (`.mid`), as it plays: repeats taken, at its tempos and dynamics, each
 * part on its own instrument. [ask] has the system's picker ask where ([EditorUiState.exportMidi]); the score's own
 * file is left as it was. What happens is said in the status line ("Exported Sonata.mid"), which screen readers read.
 */
class MidiExport internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val change: ((EditorUiState) -> EditorUiState) -> Unit,
    private val scope: CoroutineScope,
) {
    /** Asks where to export the score, suggesting its file's name or its title, with `.mid`. */
    fun ask() {
        if (state.value.saving) return
        change { it.copy(exportMidi = EditorViewModel.suggestedName(it, MID)) }
    }

    /** Writes the score to [file], chosen in the picker, off the main thread. */
    fun exportTo(file: ScoreFile) {
        val score = state.value.score
        change { it.copy(exportMidi = null, saving = true, status = "Exporting") }
        scope.launch {
            val status = withContext(Dispatchers.IO) {
                val name = runCatching { file.name() }.getOrDefault(UNNAMED)
                try {
                    file.write(MidiFiles.write(score))
                    "Exported $name"
                } catch (_: IOException) {
                    "Couldn't export $name. The file couldn't be written. Try somewhere else."
                } catch (_: SecurityException) {
                    "Couldn't export $name. SOScore isn't allowed to change this file. Try somewhere else."
                }
            }
            change { it.copy(saving = false, status = status) }
        }
    }

    /** The picker was closed without choosing a file. */
    fun cancel() = change { it.copy(exportMidi = null, status = "Not exported") }

    private companion object {
        const val MID = ".mid"
        const val UNNAMED = "the file"
    }
}

/**
 * Shows the system's picker to choose where to export a MIDI file while [name], the name it suggests, is set. The
 * file chosen goes to [onChoose]; closing the picker, to [onCancel].
 */
@Composable
internal fun MidiExportPicker(name: String?, onChoose: (ScoreFile) -> Unit, onCancel: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val chosen by rememberUpdatedState(onChoose)
    val cancel by rememberUpdatedState(onCancel)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MIDI)) { uri: Uri? ->
        if (uri == null) cancel() else chosen(DocumentFile(resolver, uri, lasting = false))
    }
    LaunchedEffect(name) {
        if (name != null) launcher.launch(name)
    }
}

/** A Standard MIDI File's media type. */
private const val MIDI = "audio/midi"
