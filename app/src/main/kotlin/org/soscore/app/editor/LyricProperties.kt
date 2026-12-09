package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.soscore.editing.Inspection
import org.soscore.editing.LyricEdits
import org.soscore.model.Syllabic

/**
 * A syllable of the lyrics: its text, its verse, its place in its word and whether it's held over the notes after it,
 * each a standard control, and taking it away. The lyrics field (`Ctrl+L` or `Enter`) changes it by typing too.
 */
@Composable
internal fun LyricProperties(inspection: Inspection.OfLyric, actions: InspectorActions) {
    val lyric = inspection.lyric
    var text by remember(lyric) { mutableStateOf(lyric.text) }
    Column {
        OutlinedTextField(text, { text = it }, label = { Text("Text") }, singleLine = true)
        InspectorButton("Change text", {
            if (text.isNotBlank()) actions.edit(LyricEdits.change(lyric.copy(text = text.trim())))
        }, actions.focusScore)
        ChoiceField("Verse", "${lyric.verse}", VERSES, { i ->
            actions.edit(LyricEdits.change(lyric.copy(verse = i + 1)))
        })
        ChoiceField(
            "Place in word",
            PLACES.getValue(lyric.syllabic),
            Syllabic.entries.map { Option(PLACES.getValue(it)) },
            { i -> actions.edit(LyricEdits.change(lyric.copy(syllabic = Syllabic.entries[i]))) },
        )
        SwitchField("Held over the notes after it", lyric.held, {
            actions.edit(LyricEdits.change(lyric.copy(held = !lyric.held)))
        })
        InspectorButton("Remove lyric", { actions.edit(LyricEdits.remove) }, actions.focusScore)
    }
}

private val VERSES = (1..LyricEdits.MAX_VERSES).map { Option("$it") }

private val PLACES = mapOf(
    Syllabic.WHOLE to "Whole word",
    Syllabic.FIRST to "First syllable",
    Syllabic.MIDDLE to "Middle syllable",
    Syllabic.LAST to "Last syllable",
)
