package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** What the File menu and its keys do. */
internal class FileActions(
    val newScore: () -> Unit,
    val open: () -> Unit,
    val save: () -> Unit,
    val saveAs: () -> Unit,
    val export: () -> Unit,
    val exportMidi: () -> Unit = {},
    val playFromStart: () -> Unit = {},
)

/**
 * The File menu, in the top bar: New score, Open, Save, Save as, Export as compressed MusicXML, Export as MIDI, and
 * Play from the start. A standard menu, so screen readers announce it as one; each item shows its shortcut, and says
 * it in words.
 */
@Composable
internal fun FileMenu(actions: FileActions, busy: Boolean, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }) { Text("File") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            FileItems(actions, busy) { open = false }
        }
    }
}

/**
 * The File menu's items, in the File menu or, in a narrow window, the "More options" menu, which [onChoose] closes
 * before the chosen action is done.
 */
@Composable
internal fun ColumnScope.FileItems(actions: FileActions, busy: Boolean, onChoose: () -> Unit) {
    val items = listOf(
        Triple("New score", "Ctrl+N" to "Control N", actions.newScore),
        Triple("Open…", "Ctrl+O" to "Control O", actions.open),
        Triple("Save", "Ctrl+S" to "Control S", actions.save),
        Triple("Save as…", "Ctrl+Shift+S" to "Control Shift S", actions.saveAs),
        Triple("Export as compressed MusicXML (.mxl)…", null, actions.export),
        Triple("Export as MIDI (.mid)…", null, actions.exportMidi),
        Triple("Play from the start", "Shift+Space" to "Shift Space", actions.playFromStart),
    )
    for ((label, keys, action) in items) {
        DropdownMenuItem(
            text = { Text(label) },
            trailingIcon = keys?.let { { Text(it.first, style = MaterialTheme.typography.labelMedium) } },
            enabled = !busy,
            modifier = Modifier.semantics {
                contentDescription =
                    if (keys == null) label.trimEnd('…') else "${label.trimEnd('…')}, ${keys.second}"
            },
            onClick = {
                onChoose()
                action()
            },
        )
    }
}

/** `Ctrl+N` starts a new score, `Ctrl+S` saves, and `Ctrl+Shift+S` saves as. Returns whether the key was used. */
internal fun fileKey(event: KeyEvent, actions: FileActions): Boolean {
    if (event.type != KeyEventType.KeyDown || !event.isCtrlPressed) return false
    val action = when {
        event.key == Key.N && !event.isShiftPressed -> actions.newScore
        event.key == Key.S && event.isShiftPressed -> actions.saveAs
        event.key == Key.S -> actions.save
        else -> return false
    }
    action()
    return true
}

/**
 * Asks before saving over [name], an opened file with content soscore can't show: saving over it would drop that
 * content, so saving a copy is offered first.
 */
@Composable
internal fun ConfirmOverwriteDialog(
    name: String,
    onSaveCopy: () -> Unit,
    onSaveOver: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Save over $name?") },
        text = {
            Text(
                "This file has content SOScore can't show yet (see the notice above the score). Saving over it " +
                    "would remove that content. Save a copy instead to keep the original as it is.",
            )
        },
        // One row, in the order they're shown, so Tab and screen readers go through them left to right.
        confirmButton = {
            Row {
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(onClick = onSaveOver) { Text("Save over it") }
                TextButton(onClick = onSaveCopy) { Text("Save a copy") }
            }
        },
    )
}
