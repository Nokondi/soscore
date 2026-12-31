package org.soscore.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.soscore.layout.ChordNames
import org.soscore.layout.ChordTyping
import org.soscore.layout.Descriptions
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreViewState
import org.soscore.render.screenBounds

/**
 * The chord symbols field, above the moment it's typing for, where [view] shows it in [layout], and its buttons, which
 * do what its keys do, for touch, Switch Access and screen readers: each a standard button, at least 48dp, wrapping
 * onto more rows at large font sizes. Screen readers hear the field as "Chord symbol, beat 2, measure 1", and each
 * move on the status line. The field keeps focus as it moves, so typing goes on. Where the notes there spell a chord
 * with no chord symbol yet, a button ("Use C7", heard as "Use the suggested chord, C seven") and `↓` put it in the
 * field.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ChordField(entry: ChordEntry, chords: ChordsEntering, view: ScoreViewState, layout: ScoreLayout) {
    val by = entry.anchor?.let { view.screenBounds(layout, it) }
    val focus = remember { FocusRequester() }
    // The text and where the caret is: a new beat's chord symbol starts with the caret at its end.
    var value by remember(entry.place) { mutableStateOf(TextFieldValue(entry.text, TextRange(entry.text.length))) }
    // The keys go to the field when it opens, and again each time it moves to another beat: after a button that moved
    // it, too, so the next chord symbol is typed straight away.
    LaunchedEffect(entry.place) { focus.requestFocus() }
    // The suggested chord symbol, in the field, with the caret at its end and the keys back in the field.
    val suggest = {
        chords.suggest()?.let {
            value = TextFieldValue(it, TextRange(it.length))
            focus.requestFocus()
        }
        Unit
    }
    val density = LocalDensity.current
    val inset = with(density) { INSET.dp.roundToPx() }
    val gap = with(density) { GAP.dp.roundToPx() }
    val width = with(density) { WIDTH.dp.roundToPx() }
    // The panel, kept whole within the score view above any soft keyboard: above the music, or below it where there's
    // no room above, and scrolled within where it's taller than the view.
    Layout(
        modifier = Modifier.fillMaxSize().imePadding(),
        content = {
            Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { new -> if (chords.type(new.text)) value = new },
                        label = { Text("Chord symbol") },
                        singleLine = true,
                        // Chord symbols are letters, signs and numbers, not words: no capitals or corrections forced.
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                        ),
                        modifier = Modifier
                            .focusRequester(focus)
                            // A hardware keyboard's keys reach the soft keyboard first, which would type Shift+Space as
                            // a space; they're taken before it, and where there's none, as in tests, before the field.
                            .onInterceptKeyBeforeSoftKeyboard { chordKey(it, chords, suggest) }
                            .onPreviewKeyEvent { chordKey(it, chords, suggest) }
                            .semantics { contentDescription = Descriptions.spoken(entry.label) },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        entry.suggestion?.let { chord ->
                            val spoken = Descriptions.spoken("Use the suggested chord, ${ChordNames.of(chord)}")
                            OutlinedButton(suggest, Modifier.semantics { contentDescription = spoken }) {
                                Text("Use ${ChordTyping.typed(chord)}")
                            }
                        }
                        OutlinedButton(chords::previous) { Text("Previous beat") }
                        OutlinedButton(chords::next) { Text("Next beat") }
                        OutlinedButton(chords::done) { Text("Done") }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val panel = measurables.single().measure(
            Constraints(maxWidth = minOf(width, constraints.maxWidth), maxHeight = constraints.maxHeight),
        )
        val area = IntSize(constraints.maxWidth, constraints.maxHeight)
        val at = lyricPanelPlace(by, IntSize(panel.width, panel.height), area, inset, gap, aboveFirst = true)
        layout(area.width, area.height) { panel.place(at) }
    }
}

/**
 * The chord symbols field's own keys: `Shift+Space` goes back a beat; `Enter` finishes, and `Esc` too, leaving the
 * chord symbol as it was if what's typed can't be read; `↓` puts the suggested chord symbol in the field ([suggest]).
 * `Space` itself is typed, and [ChordsEntering.type] acts on it, so a phone's keyboard works as a hardware one does.
 * Returns whether the key was used.
 */
private fun chordKey(event: KeyEvent, chords: ChordsEntering, suggest: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) {
        // The key up of Enter or Escape is used too, so nothing else acts on it.
        return event.key in FINISH
    }
    if (event.isCtrlPressed || event.isAltPressed) return false
    when {
        event.isShiftPressed && event.key == Key.Spacebar -> chords.previous()
        event.key == Key.Escape -> chords.escape()
        event.key == Key.DirectionDown && !event.isShiftPressed -> suggest()
        event.key in FINISH -> chords.done()
        else -> return false
    }
    return true
}

private val FINISH = setOf(Key.Enter, Key.NumPadEnter, Key.Escape)

/** The field's widest, and how far it starts left of its moment and above it, in dp. */
private const val WIDTH = 360
private const val INSET = 16
private const val GAP = 8
