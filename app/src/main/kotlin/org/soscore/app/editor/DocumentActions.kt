package org.soscore.app.editor

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File
import org.soscore.app.files.DocumentStore
import org.soscore.app.files.PickedFile

/** What [DocumentEffects] does with the score's document. */
internal class DocumentActions(
    /** Leaves the editor, back to the Library. */
    val close: () -> Unit,
    /** Shows the file picker to open a file. */
    val openFile: () -> Unit,
    /** Asks whether to save, if need be, before leaving. */
    val leave: (Leaving) -> Unit,
    /** The screen has done what it was asked to carry on with. */
    val proceeded: () -> Unit,
    /** Keeps a draft of unsaved changes now. */
    val keepDraft: () -> Unit,
)

/**
 * What the editor does with the score's file over its life: keeps a draft when the app goes into the background,
 * where it may be closed without asking; asks whether to save before Back returns to the Library with unsaved
 * changes; and opens a file (with [onOpen] given the file picked) or closes, as [proceed] asks, once
 * changes are saved or let go. [actions] makes what it does, given the action that shows the file picker.
 */
@Composable
internal fun DocumentEffects(
    proceed: Leaving?,
    onOpen: (PickedFile) -> Unit,
    actions: (pickFile: () -> Unit) -> DocumentActions,
) {
    val pickFile = rememberOpenFile(onOpen)
    val current by rememberUpdatedState(remember(pickFile) { actions(pickFile) })
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { current.keepDraft() }
    // Back goes to the Library, asking first whether to save unsaved changes.
    BackHandler { current.leave(Leaving.CLOSE) }
    LaunchedEffect(proceed) {
        when (proceed) {
            Leaving.OPEN -> current.openFile()
            Leaving.CLOSE -> current.close()
            Leaving.NEW, Leaving.RECEIVED, null -> Unit
        }
        if (proceed != null) current.proceeded()
    }
}

/**
 * Asks whether to save the changes to [name] before [leaving] loses them: Save, Don't save, or Cancel, which stays.
 */
@Composable
internal fun SaveChangesDialog(
    name: String,
    leaving: Leaving,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    val then = when (leaving) {
        Leaving.NEW -> "before starting a new score"
        Leaving.OPEN, Leaving.RECEIVED -> "before opening another file"
        Leaving.CLOSE -> "before closing"
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Save changes to $name?") },
        text = { Text("Save the changes $then? If you don't save them, they'll be lost.") },
        // One row, in the order they're shown, so Tab and screen readers go through them left to right: the
        // dialog's own slots for the buttons put them in another order from the one on screen.
        confirmButton = {
            Row {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = onDiscard) { Text("Don't save") }
                TextButton(onClick = onSave) { Text("Save") }
            }
        },
    )
}

/** What the document's effects do, on [viewModel], with [pickFile] showing the file picker and [close] leaving. */
internal fun documentActions(viewModel: EditorViewModel, pickFile: () -> Unit, close: () -> Unit) = DocumentActions(
    close = close,
    openFile = pickFile,
    leave = viewModel.documents::leave,
    proceeded = viewModel.documents::proceeded,
    keepDraft = viewModel.drafts::keepNow,
)
