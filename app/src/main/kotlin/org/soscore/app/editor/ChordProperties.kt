package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.soscore.editing.ChordEdits
import org.soscore.layout.ChordTyping
import org.soscore.model.DirectionContent

/**
 * The selected note's or rest's buttons that open the lyrics field (for a note, if [lyrics]) and the chord symbols
 * field at it, as its menu's items and `Ctrl+L` and `Ctrl+K` do: there to see, and a tap away, by touch.
 */
@Composable
internal fun EntryButtons(actions: InspectorActions, lyrics: Boolean = true) {
    if (lyrics) InspectorButton(ADD_LYRICS, actions.lyrics, actions.focusScore)
    InspectorButton(ADD_CHORD, actions.chords, actions.focusScore)
}

/**
 * A chord symbol's name in the inspector, typed as it's written ("Bbm7b5/F") and changed by its button; one that
 * can't be read is refused, saying what was understood. Nothing typed takes it away.
 */
@Composable
internal fun ChordProperties(content: DirectionContent.ChordSymbol, actions: InspectorActions) {
    var text by remember(content) { mutableStateOf(ChordTyping.typed(content)) }
    Column {
        OutlinedTextField(text, { text = it }, label = { Text("Chord symbol") }, singleLine = true)
        InspectorButton("Change chord symbol", { actions.edit(ChordEdits.typed(text)) }, actions.focusScore)
    }
}
