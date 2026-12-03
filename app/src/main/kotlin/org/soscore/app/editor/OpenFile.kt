package org.soscore.app.editor

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.FileNotFoundException
import org.soscore.app.files.OpenResult
import org.soscore.app.files.PickedFile

/**
 * Returns an action that asks the user for a file with the system's file picker, then passes it to [onOpen]. Its
 * name and contents are only looked up when asked for, as a slow document provider would hold up the main thread.
 *
 * Every kind of file is offered: many file providers don't label `.musicxml` and `.mxl` files as MusicXML, and the
 * reader works out what a file is from its contents, so a wrong choice gets a plain message instead.
 */
@Composable
fun rememberOpenFile(onOpen: (PickedFile) -> Unit): () -> Unit {
    val resolver = LocalContext.current.contentResolver
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // Null when the user backs out of the picker: nothing to do.
        uri ?: return@rememberLauncherForActivityResult
        // Kept, so the file can be saved back to, and reopened after the app is closed. A provider that gives no
        // lasting write permission may still take a save now; if not, saving offers to save a copy instead.
        val kept = DocumentFile.keepPermission(resolver, uri)
        onOpen(DocumentPick(resolver, uri, lasting = kept.read))
    }
    return remember(launcher) { { launcher.launch(arrayOf("*/*")) } }
}

/** The file's name as the user knows it, such as "Sonata.musicxml". */
internal fun displayName(resolver: ContentResolver, uri: Uri): String =
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        cursor.takeIf { it.moveToFirst() }?.getString(0)
    } ?: uri.lastPathSegment ?: "the file"

/**
 * Says, above the score, that the open file has content soscore can't show yet, with buttons to see what and to
 * dismiss the notice. The text sits above the buttons so neither is squeezed at large font sizes.
 */
@Composable
fun WarningsNotice(kinds: Int, onDetails: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp)) {
            val what = if (kinds == 1) "1 kind of content" else "$kinds kinds of content"
            Text(
                "This file has $what that soscore can't show yet, so the score may look incomplete.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDetails) { Text("Show details") }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

/** Lists what the open file has that soscore can't show yet, one item per kind, in plain words. */
@Composable
fun WarningDetails(warnings: List<String>, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Not shown from this file") },
        text = {
            // Focusable, so the list can be scrolled from the keyboard when it's longer than the dialog.
            Column(Modifier.focusable().verticalScroll(rememberScrollState())) {
                for (warning in warnings) Text(warning, Modifier.padding(vertical = 6.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Says why a file couldn't be opened. */
@Composable
fun OpenErrorDialog(error: OpenResult.Failed, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Couldn't open ${error.name}") },
        text = { Text(error.message) },
        confirmButton = { TextButton(onClick = onClose) { Text("OK") } },
    )
}

/**
 * The document [uri], picked to open: read, and saved back to, through its provider, if [canSave]. One another app
 * sent can't always be saved back to: an email's attachment, say; saving it asks where. Nor can it always be found
 * again once soscore closes ([lasting]); if not, it isn't reopened or listed as recent. Whether it can be found again
 * doesn't depend on whether it can be saved back to: one kept to read only is still reopened and listed.
 */
internal class DocumentPick(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val canSave: Boolean = true,
    private val lasting: Boolean = true,
) : PickedFile {
    override fun name() = displayName(resolver, uri)

    override fun open() = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    override fun writable() = if (canSave) DocumentFile.opened(resolver, uri, lasting) else null

    override fun uri(): String? = uri.toString().takeIf { lasting }
}
