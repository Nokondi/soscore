package org.soscore.app.editor

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** A keyboard shortcut: its [keys] as shown ("Ctrl+Z"), as spoken ("Control Z"), and what it does. */
internal class Shortcut(val keys: String, val spoken: String, val action: String)

internal class ShortcutGroup(val title: String, val shortcuts: List<Shortcut>)

/** Every keyboard shortcut, as the shortcuts list shows them. Add each new one here. */
internal val SHORTCUTS = listOf(
    ShortcutGroup(
        "Anywhere",
        listOf(
            Shortcut("Ctrl+E", "Control E", "Switch between Add and Edit mode"),
            Shortcut("Ctrl+Z", "Control Z", "Undo"),
            Shortcut("Ctrl+Y or Ctrl+Shift+Z", "Control Y, or Control Shift Z", "Redo"),
            Shortcut("Ctrl+N", "Control N", "Start a new piano score"),
            Shortcut("Ctrl+O", "Control O", "Open a file"),
            Shortcut("Ctrl+S", "Control S", "Save"),
            Shortcut("Ctrl+Shift+S", "Control Shift S", "Save as a new file"),
            Shortcut("Ctrl+Shift+C", "Control Shift C", "Add a clef"),
            Shortcut("Ctrl+Shift+K", "Control Shift K", "Add a key signature"),
            Shortcut("Ctrl+Shift+T", "Control Shift T", "Add a time signature"),
            Shortcut("Ctrl+Shift+B", "Control Shift B", "Add a barline, repeat, or first or second ending"),
            Shortcut("Ctrl+Shift+D", "Control Shift D", "Add a dynamic"),
            Shortcut("Ctrl+Shift+X", "Control Shift X", "Add text"),
            Shortcut("Ctrl+Shift+M", "Control Shift M", "Add a tempo mark"),
            Shortcut("Ctrl+Shift+A", "Control Shift A", "Add or remove an articulation or fermata, from a list"),
            Shortcut("Ctrl+Shift+G", "Control Shift G", "Add or remove an arpeggio, glissando or slide, from a list"),
            Shortcut("Ctrl+Shift+N", "Control Shift N", "Add a grace note before the note, from a list"),
            Shortcut("Ctrl+Shift+P", "Control Shift P", "Add a pedal mark under the note or measures, from a list"),
            Shortcut("Ctrl+L", "Control L", "Add or change lyrics under the note, in a field that moves note by note"),
            Shortcut("Space", "Space", "In the lyrics field: end the word and go to the next note"),
            Shortcut("-", "Hyphen", "In the lyrics field: end the syllable, joined to the next, and go on"),
            Shortcut("_", "Underscore", "In the lyrics field: hold the syllable over the next note"),
            Shortcut("Shift+Tab", "Shift Tab", "In the lyrics field: go back a note"),
            Shortcut("Shift+Space", "Shift Space", "In the lyrics field: type a space in the syllable"),
            Shortcut("Ctrl+-", "Control Hyphen", "In the lyrics field: type a hyphen in the syllable"),
            Shortcut("Ctrl+↑/↓", "Control Up or Down", "In the lyrics field: go to the verse above or below"),
            Shortcut("Enter, Esc", "Enter, Escape", "In the lyrics field: finish"),
            Shortcut("Ctrl+K", "Control K", "Add or change a chord symbol, in a field that moves beat by beat"),
            Shortcut("Space", "Space", "In the chord symbols field: go to the next beat"),
            Shortcut("Shift+Space", "Shift Space", "In the chord symbols field: go back a beat"),
            Shortcut("↓", "Down arrow", "In the chord symbols field: use the chord suggested from the notes"),
            Shortcut("Enter", "Enter", "On a selected chord symbol: change it in the chord symbols field"),
            Shortcut("Enter, Esc", "Enter, Escape", "In the chord symbols field: finish"),
            Shortcut("Ctrl+Shift+L", "Control Shift L", "Read the verse, as words, to the end of the line of music"),
            Shortcut("Insert", "Insert", "Insert measures before the selection, or the cursor's measure"),
            Shortcut("Ctrl+B", "Control B", "Add a measure at the end"),
            Shortcut(
                "Ctrl+Delete or Ctrl+Backspace",
                "Control Delete, or Control Backspace",
                "Delete the selected measures, or the cursor's measure",
            ),
            Shortcut("Ctrl+I", "Control I", "Show or hide the inspector"),
            Shortcut("Ctrl+/", "Control slash", "List keyboard shortcuts"),
        ),
    ),
    ShortcutGroup(
        "Score view",
        listOf(
            Shortcut("Ctrl+= and Ctrl+−", "Control equals, and Control minus", "Zoom in and out"),
            Shortcut("Ctrl+0", "Control zero", "Fit the page width, or in the continuous view the line's height"),
            Shortcut("Ctrl+Shift+V", "Control Shift V", "Switch between the page view and the continuous view"),
            Shortcut("Space", "Space", "Play from the selection or the cursor, or stop playing"),
            Shortcut("Shift+Space", "Shift Space", "Play from the start"),
        ),
    ),
    ShortcutGroup(
        "Entering music, in Add mode",
        listOf(
            Shortcut("← and →", "Left and right arrows", "Move the cursor by the note length, or past a note"),
            Shortcut("↑ and ↓", "Up and down arrows", "Move the cursor up or down a step"),
            Shortcut("Ctrl+↑ and Ctrl+↓", "Control up and down arrows", "Move the cursor up or down an octave"),
            Shortcut("Alt+↑ and Alt+↓", "Alt up and down arrows", "Move the cursor to the staff above or below"),
            Shortcut("Home and End", "Home and End", "Start and end of the staff"),
            Shortcut("A to G", "A to G", "Enter that note at the cursor, nearest the note before"),
            Shortcut("Shift+A to G", "Shift A to G", "Add that note above the chord just entered"),
            Shortcut("Enter", "Enter", "Enter a note at the cursor's pitch, or the sign chosen in the palette"),
            Shortcut("Esc", "Escape", "Go back from a sign chosen in the palette to entering notes"),
            Shortcut("R", "R", "Enter a rest"),
            Shortcut("S", "S", "Start a slur at the note just entered, which the next notes join; S again ends it"),
            Shortcut(
                "< and >",
                "Less than, and greater than",
                "Start a crescendo or diminuendo hairpin at the cursor; either again ends it at the cursor",
            ),
            Shortcut(
                "2 to 7, and .",
                "2 to 7, and period",
                "Choose the length to enter, from thirty-second to whole, and dot it",
            ),
            Shortcut(
                "Ctrl+3, and Ctrl+2, 4, 5 and 6",
                "Control 3, and Control 2, 4, 5 and 6",
                "Enter a triplet in the time of the length chosen, or a duplet, quadruplet, quintuplet or sextuplet",
            ),
            Shortcut("+, − and T", "Plus, minus and T", "Sharpen, flatten or tie the note just entered"),
            Shortcut(
                "Shift+P, W, N, V, O and H",
                "Shift P, W, N, V, O and H",
                "Add or remove a staccato, staccatissimo, tenuto, accent, marcato or fermata on the note just entered",
            ),
        ),
    ),
    ShortcutGroup(
        "Selecting, in Edit mode",
        listOf(
            Shortcut("← and →", "Left and right arrows", "Previous and next symbol"),
            Shortcut("Home and End", "Home and End", "First and last symbol"),
            Shortcut("Esc", "Escape", "Select nothing"),
            Shortcut("Shift+← and Shift+→", "Shift left and right arrows", "Select a range, and extend it by measures"),
            Shortcut("Shift+↑ and Shift+↓", "Shift up and down arrows", "Extend the range to the staff above or below"),
            Shortcut("Ctrl+A", "Control A", "Select the whole score"),
        ),
    ),
    ShortcutGroup(
        "Changing the selected notes and rests, or every one in a range, in Edit mode",
        listOf(
            Shortcut("↑ and ↓", "Up and down arrows", "Move up or down a step, in the key"),
            Shortcut("Ctrl+↑ and Ctrl+↓", "Control up and down arrows", "Move up or down an octave"),
            Shortcut("+ and −", "Plus and minus", "Sharpen and flatten"),
            Shortcut("T", "T", "Add or remove a tie to the next note"),
            Shortcut("S", "S", "Slur the note to the next, or extend its slur to the note after"),
            Shortcut("Shift+S", "Shift S", "Shorten the slur by a note, or remove it"),
            Shortcut(
                "< and >",
                "Less than, and greater than",
                "Add a crescendo or diminuendo hairpin to the next note; on a selected hairpin, lengthen or change it",
            ),
            Shortcut(
                "Alt+Shift+← and Alt+Shift+→",
                "Alt Shift left and right arrows",
                "Shorten or lengthen the selected hairpin by a note",
            ),
            Shortcut("X", "X", "Turn the stem up, then down, then back to automatic"),
            Shortcut("Shift+P", "Shift P", "Add or remove a staccato"),
            Shortcut("Shift+W", "Shift W", "Add or remove a staccatissimo"),
            Shortcut("Shift+N", "Shift N", "Add or remove a tenuto"),
            Shortcut("Shift+V", "Shift V", "Add or remove an accent"),
            Shortcut("Shift+O", "Shift O", "Add or remove a marcato"),
            Shortcut("Shift+H", "Shift H", "Add or remove a fermata, on notes or rests"),
            Shortcut(
                "2 to 7",
                "2 to 7",
                "Change the length: 2 thirty-second, 3 sixteenth, 4 eighth, 5 quarter, 6 half, 7 whole",
            ),
            Shortcut(".", "Period", "Add or remove a dot"),
            Shortcut(
                "Ctrl+3, and Ctrl+2, 4, 5 and 6",
                "Control 3, and Control 2, 4, 5 and 6",
                "Make the note or rest a triplet, or a duplet, quadruplet, quintuplet or sextuplet; again to remove it",
            ),
            Shortcut(
                "Delete or Backspace",
                "Delete or Backspace",
                "Turn a note into a rest, or take it out of its chord; clear a range",
            ),
            Shortcut("A to G", "A to G", "Turn a rest into that note, or change a note to it"),
            Shortcut("Alt+← and Alt+→", "Alt left and right arrows", "Swap with the previous or next note or rest"),
            Shortcut("Shift+F10 or the menu key", "Shift F10, or the menu key", "Open the menu of the selection"),
            Shortcut("Ctrl+C, Ctrl+X and Ctrl+V", "Control C, X and V", "Copy, cut and paste a note, rest or range"),
        ),
    ),
)

/** Lists every keyboard shortcut, in groups, each group's title a heading for screen readers. */
@Composable
fun ShortcutsDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Keyboard shortcuts") },
        text = {
            // Focusable, so the list can be scrolled from the keyboard when it's longer than the dialog.
            Column(Modifier.focusable().verticalScroll(rememberScrollState())) {
                for (group in SHORTCUTS) {
                    Text(
                        group.title,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                    )
                    for (s in group.shortcuts) ShortcutRow(s)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** One shortcut: its keys, then what it does, read as one item ("Control Z: Undo"). */
@Composable
private fun ShortcutRow(shortcut: Shortcut) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clearAndSetSemantics { contentDescription = "${shortcut.spoken}: ${shortcut.action}" },
    ) {
        Text(shortcut.keys, Modifier.weight(KEYS_SHARE), style = MaterialTheme.typography.labelLarge)
        Text(shortcut.action, Modifier.weight(1f - KEYS_SHARE), style = MaterialTheme.typography.bodyMedium)
    }
}

/** How much of a row the keys take, the rest being what they do. Both wrap at large font sizes. */
private const val KEYS_SHARE = 0.4f
