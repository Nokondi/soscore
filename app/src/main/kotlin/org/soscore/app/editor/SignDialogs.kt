package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import org.soscore.editing.Edit
import org.soscore.editing.InputCursor
import org.soscore.editing.MarkEdits
import org.soscore.layout.Descriptions
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.TimeSignature

/** One field of a sign dialog: its [label], what's typed, and whether it holds a number. */
private class Field(val label: String, val number: Boolean = false) {
    var value by mutableStateOf(TextFieldValue(""))
}

/**
 * The dialog that asks for a sign the panel doesn't list: a time signature, text, or a tempo, by [kind]. Its fields
 * are labelled for screen readers; what's wrong with what's typed is said under the field and given to TalkBack as
 * an error. [onDone] gets the edit to make. Changing a mark, its fields start with its [values], selected, so typing
 * replaces them and an arrow key keeps them to edit, and its button says Change.
 */
@Composable
internal fun SignDialog(
    kind: SignKind,
    values: List<String>,
    onDone: (String, (InputCursor?) -> Edit) -> Unit,
    onClose: () -> Unit,
) {
    val fields = remember(kind, values) {
        fieldsOf(kind).onEachIndexed { i, field ->
            val start = values.getOrElse(i) { "" }
            field.value = TextFieldValue(start, TextRange(0, start.length))
        }
    }
    var error by remember(kind) { mutableStateOf<Made.Wrong?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(kind) { first.requestFocus() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(TITLES.getValue(kind)) },
        text = {
            Column {
                fields.forEachIndexed { i, field ->
                    val wrong = error?.takeIf { it.field == i }?.reason
                    OutlinedTextField(
                        value = field.value,
                        onValueChange = {
                            field.value = it
                            error = null
                        },
                        label = { Text(field.label) },
                        singleLine = true,
                        isError = wrong != null,
                        supportingText = wrong?.let { { Text(it) } },
                        keyboardOptions = if (field.number) {
                            KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                            )
                        } else {
                            KeyboardOptions.Default
                        },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .semantics { wrong?.let { error(it) } },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (val made = made(kind, fields.map { it.value.text.trim() })) {
                    is Made.Sign -> onDone(made.name, made.make)
                    is Made.Wrong -> error = made
                }
            }) { Text(if (values.isEmpty()) "Add" else "Change") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

private fun fieldsOf(kind: SignKind): List<Field> = when (kind) {
    SignKind.TIME -> listOf(
        Field("Beats in a measure", number = true),
        Field("Beat: 2, 4, 8 or 16", number = true),
    )

    SignKind.TEMPO -> listOf(
        Field("Tempo text, such as Allegro"),
        Field("Quarter notes a minute", number = true),
    )

    else -> listOf(Field("Text"))
}

private val TITLES = mapOf(
    SignKind.TIME to "Time signature",
    SignKind.TEXT to "Text",
    SignKind.TEMPO to "Tempo",
)

/** What a sign dialog's fields make: a sign, or what's wrong with them. */
internal sealed interface Made {
    /** A sign, [name]d as the status line says it ("5 over 8"), and how to make it at a cursor. */
    class Sign(val name: String, val make: (InputCursor?) -> Edit) : Made

    /** What's wrong, and with which of the dialog's fields. */
    class Wrong(val reason: String, val field: Int = 0) : Made
}

/**
 * The sign [values], typed into [kind]'s dialog, make. A tempo's speed counts [beat]s a minute: quarter notes in the
 * dialog, and the mark's own beat in the inspector, so a dotted-quarter mark stays one.
 */
internal fun made(kind: SignKind, values: List<String>, beat: Duration = Duration.QUARTER): Made = when (kind) {
    SignKind.TIME -> madeTime(values[0].toIntOrNull(), values[1].toIntOrNull())
    SignKind.TEMPO -> madeTempo(values[0], values[1], beat)
    else -> madeText(values[0])
}

private fun madeTime(beats: Int?, beatType: Int?): Made = when {
    beats == null || beats !in 1..MAX_BEATS -> Made.Wrong("Beats must be a number from 1 to $MAX_BEATS.")

    beatType == null || beatType !in BEAT_TYPES -> Made.Wrong("The beat must be 2, 4, 8 or 16.", field = 1)

    else -> TimeSignature(beats, beatType).let { time ->
        Made.Sign(Signs.timeSpoken(time)) { at -> MarkEdits.time(time, at) }
    }
}

private fun madeTempo(text: String, speedText: String, beat: Duration): Made {
    val speed = speedText.toIntOrNull()
    return when {
        speedText.isNotEmpty() && (speed == null || speed !in 1..MAX_SPEED) ->
            Made.Wrong("The speed must be a number from 1 to $MAX_SPEED, or left empty.", field = 1)

        text.isEmpty() && speed == null -> Made.Wrong("Type tempo text, a speed, or both.")

        else -> {
            val tempo = DirectionContent.Tempo(text, speed?.let { beat }, speed)
            Made.Sign(Descriptions.direction(tempo).removePrefix("tempo, ")) { at -> MarkEdits.direction(tempo, at) }
        }
    }
}

private fun madeText(text: String): Made = if (text.isEmpty()) {
    Made.Wrong("Type the text first.")
} else {
    Made.Sign(text) { at -> MarkEdits.direction(DirectionContent.Text(text), at) }
}

/** Limits for what's typed: few pieces need more than 32 beats in a measure, or a speed over 400. */
private const val MAX_BEATS = 32
private const val MAX_SPEED = 400
private val BEAT_TYPES = setOf(2, 4, 8, 16)
