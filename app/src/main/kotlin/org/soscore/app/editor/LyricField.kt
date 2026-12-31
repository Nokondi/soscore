package org.soscore.app.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.soscore.editing.LyricEdits
import org.soscore.editing.LyricEnd
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.Rect
import org.soscore.layout.ScoreLayout
import org.soscore.render.ScoreViewState
import org.soscore.render.screenBounds

/**
 * The lyrics field, under the note it's typing for, where [view] shows it in [layout], and its
 * buttons, which do what its keys do, for touch, Switch Access and screen readers: each a standard button, at least
 * 48dp, wrapping onto more rows at large font sizes. Screen readers hear the field as "Lyric, verse 1, under C 4, …",
 * and each move on the status line. The field keeps focus as it moves, so typing goes on.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun LyricField(entry: LyricEntry, lyrics: LyricsEntering, view: ScoreViewState, layout: ScoreLayout) {
    val under = view.screenBounds(layout, ElementRef.NoteRef(entry.eventId, 0))
    val focus = remember { FocusRequester() }
    // The text and where the caret is: a new note's or verse's syllable starts with the caret at its end.
    var value by remember(entry.eventId, entry.verse) {
        mutableStateOf(TextFieldValue(entry.text, TextRange(entry.text.length)))
    }
    // The keys go to the field when it opens, and again each time it moves to another note or verse: after a button
    // that moved it, too, so the next syllable is typed straight away.
    LaunchedEffect(entry.eventId, entry.verse) { focus.requestFocus() }
    val density = LocalDensity.current
    val inset = with(density) { INSET.dp.roundToPx() }
    val gap = with(density) { GAP.dp.roundToPx() }
    val width = with(density) { WIDTH.dp.roundToPx() }
    // The panel, kept whole within the score view above any soft keyboard: below the note, or above it where there's
    // no room below, and scrolled within where it's taller than the view.
    Layout(
        modifier = Modifier.fillMaxSize().imePadding(),
        content = {
            Surface(tonalElevation = 3.dp, shadowElevation = 3.dp, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
                    val typeAsWritten = { typed: String ->
                        val text = value.text.replaceRange(value.selection.min, value.selection.max, typed)
                        value = TextFieldValue(text, TextRange(value.selection.min + typed.length))
                        lyrics.typeAsWritten(text)
                    }
                    OutlinedTextField(
                        value = value,
                        onValueChange = { new -> if (lyrics.type(new.text)) value = new },
                        label = { Text("Lyric, verse ${entry.verse}") },
                        singleLine = true,
                        modifier = Modifier
                            .focusRequester(focus)
                            // A hardware keyboard's keys reach the soft keyboard first, which would type Shift+Space as
                            // a space; they're taken before it, and where there's none, as in tests, before the field.
                            .onInterceptKeyBeforeSoftKeyboard { lyricKey(it, lyrics, typeAsWritten) }
                            .onPreviewKeyEvent { lyricKey(it, lyrics, typeAsWritten) }
                            .semantics { contentDescription = Descriptions.spoken(entry.label) },
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton({ lyrics.next(LyricEnd.SYLLABLE) }) { Text("Next syllable") }
                        OutlinedButton({ lyrics.next(LyricEnd.WORD) }) { Text("Next word") }
                        OutlinedButton({ lyrics.next(LyricEnd.HELD) }) { Text("Hold over next note") }
                        OutlinedButton(lyrics::previous) { Text("Previous note") }
                        OutlinedButton({ lyrics.verse(-1) }, enabled = entry.verse > 1) { Text("Verse above") }
                        OutlinedButton({ lyrics.verse(1) }, enabled = entry.verse < LyricEdits.MAX_VERSES) {
                            Text("Verse below")
                        }
                        OutlinedButton(lyrics::done) { Text("Done") }
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val panel = measurables.single().measure(
            Constraints(maxWidth = minOf(width, constraints.maxWidth), maxHeight = constraints.maxHeight),
        )
        val area = IntSize(constraints.maxWidth, constraints.maxHeight)
        val at = lyricPanelPlace(under, IntSize(panel.width, panel.height), area, inset, gap)
        layout(area.width, area.height) { panel.place(at) }
    }
}

/**
 * Where the lyrics panel, [panel] big, goes in an [area] of the score view, for a note at [note] (on the view, in
 * pixels; null if it isn't shown): starting [inset] left of the note, within the area, and [gap] below the note where
 * it fits there, else [gap] above it where it fits there, else as low as it fits. [aboveFirst] tries above before
 * below, as the chord symbols field does. It's never placed outside the area, so all of it, its Done button too, can
 * be reached.
 */
internal fun lyricPanelPlace(
    note: Rect?,
    panel: IntSize,
    area: IntSize,
    inset: Int,
    gap: Int,
    aboveFirst: Boolean = false,
): IntOffset {
    val x = ((note?.left?.roundToInt() ?: 0) - inset).coerceIn(0, maxOf(0, area.width - panel.width))
    val lowest = maxOf(0, area.height - panel.height)
    if (note == null) return IntOffset(x, 0)
    val below = (note.bottom.roundToInt() + gap).takeIf { it + panel.height <= area.height }?.coerceAtLeast(0)
    val above = (note.top.roundToInt() - gap - panel.height).takeIf { it >= 0 }
    val y = (if (aboveFirst) above ?: below else below ?: above) ?: lowest
    return IntOffset(x, y)
}

/**
 * The lyrics field's own keys: `Shift+Space`, `Ctrl+-` and `Ctrl+Shift+-` type a space, hyphen or underscore as
 * text, by [typeAsWritten] (Android keeps `Ctrl+Space` for switching keyboard language); `Shift+Tab` goes back a note
 * (`Tab` still goes on to the buttons, and back from them); `Ctrl+↑/↓` go to the verse above or below; `Enter` and
 * `Esc` finish. Space, hyphen and underscore themselves are typed, and [LyricsEntering.type] acts on them, so a
 * phone's keyboard works as a hardware one does. Returns whether the key was used.
 */
private fun lyricKey(event: KeyEvent, lyrics: LyricsEntering, typeAsWritten: (String) -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) {
        // The key up of Enter or Escape is used too, so nothing else acts on it.
        return event.key in USED
    }
    if (event.isCtrlPressed) return lyricCtrlKey(event, lyrics, typeAsWritten)
    when {
        event.isShiftPressed && event.key == Key.Spacebar -> typeAsWritten(" ")
        event.isShiftPressed && event.key == Key.Tab -> lyrics.previous()
        event.key in USED -> lyrics.done()
        else -> return false
    }
    return true
}

/** The lyrics field's keys with `Ctrl`: see [lyricKey]. */
private fun lyricCtrlKey(event: KeyEvent, lyrics: LyricsEntering, typeAsWritten: (String) -> Unit): Boolean {
    when (event.key) {
        Key.Minus -> typeAsWritten(if (event.isShiftPressed) "_" else "-")
        Key.DirectionUp -> lyrics.verse(-1)
        Key.DirectionDown -> lyrics.verse(1)
        else -> return false
    }
    return true
}

private val USED = setOf(Key.Enter, Key.NumPadEnter, Key.Escape)

/** The field's widest, and how far it starts left of its note and below it, in dp. */
private const val WIDTH = 360
private const val INSET = 16
private const val GAP = 8
