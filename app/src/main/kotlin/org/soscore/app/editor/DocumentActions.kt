package org.soscore.app.editor

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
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
    /** Starts keeping drafts in a store, recovering one, or reopening the last file. */
    val attach: (DocumentStore, (String) -> DocumentPick) -> Unit,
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
 * What the editor does with the score's file over its life: keeps drafts in the app's storage, from the first
 * time it's shown (recovering a draft left from last time, or reopening the file that was open); keeps one when the
 * app goes into the background, where it may be closed without asking; asks whether to save before Back closes it
 * with unsaved changes; and opens a file (with [onOpen] given the file picked) or closes, as [proceed] asks, once
 * changes are saved or let go. [actions] makes what it does, given the action that shows the file picker.
 */
@Composable
internal fun DocumentEffects(
    unsaved: Boolean,
    proceed: Leaving?,
    onOpen: (PickedFile) -> Unit,
    actions: (pickFile: () -> Unit) -> DocumentActions,
) {
    val context = LocalContext.current
    val pickFile = rememberOpenFile(onOpen)
    val current by rememberUpdatedState(remember(pickFile) { actions(pickFile) })
    LaunchedEffect(Unit) {
        val resolver = context.contentResolver
        current.attach(DocumentStore(File(context.filesDir, "documents"))) { DocumentPick(resolver, Uri.parse(it)) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { current.keepDraft() }
    BackHandler(enabled = unsaved) { current.leave(Leaving.CLOSE) }
    LaunchedEffect(proceed) {
        when (proceed) {
            Leaving.OPEN -> current.openFile()
            Leaving.CLOSE -> (context as? Activity)?.finish()
            Leaving.NEW, null -> Unit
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
        Leaving.OPEN -> "before opening another file"
        Leaving.CLOSE -> "before closing"
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Save changes to $name?") },
        text = { Text("Save the changes $then? If you don't save them, they'll be lost.") },
        confirmButton = { TextButton(onClick = onSave) { Text("Save") } },
        dismissButton = {
            TextButton(onClick = onDiscard) { Text("Don't save") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        },
    )
}

/** What the document's effects do, on [viewModel], with [pickFile] showing the file picker. */
internal fun documentActions(viewModel: EditorViewModel, pickFile: () -> Unit) = DocumentActions(
    attach = { store, reopen -> viewModel.drafts.attach(store, reopen) },
    openFile = pickFile,
    leave = viewModel.documents::leave,
    proceeded = viewModel.documents::proceeded,
    keepDraft = viewModel.drafts::keepNow,
)
