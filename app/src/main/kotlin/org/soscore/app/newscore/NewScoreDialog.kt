package org.soscore.app.newscore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.soscore.app.editor.Signs
import org.soscore.editing.NewScore

/**
 * The New Score form: title, composer, instruments, key, time signature, tempo and number of measures, as standard
 * labelled controls, so screen readers, the keyboard and Switch Access all reach them. The title field takes focus
 * when it opens, Tab moves from field to field, and Escape or Back closes it. "Create score" gives [onCreate] the
 * score asked for, or, if a field is wrong, says what's wrong under it and moves focus there.
 */
@Composable
fun NewScoreDialog(onCreate: (NewScore) -> Unit, onCancel: () -> Unit) {
    // Kept when Android recreates the screen, as when the device is turned, so nothing filled in is lost.
    val form = rememberSaveable(saver = NewScoreForm.Saver) { NewScoreForm() }
    val focus = remember { FormFocus() }
    val create = {
        form.result()?.let(onCreate) ?: form.error?.let { focus.of(it.field).requestFocus() }
        Unit
    }
    LaunchedEffect(Unit) { focus.title.requestFocus() }
    // The window draws behind the system bars and the on-screen keyboard, and the form keeps clear of them, so the
    // keyboard never hides its buttons: the fields scroll instead.
    val window = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    Dialog(onDismissRequest = onCancel, properties = window) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Form(form, focus, create, onCancel)
        }
    }
}

/** The form itself: its title, the fields, which scroll, and Cancel and Create score below them. */
@Composable
private fun Form(form: NewScoreForm, focus: FormFocus, create: () -> Unit, onCancel: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier
            .padding(24.dp)
            .widthIn(max = 720.dp)
            .semantics { paneTitle = TITLE },
    ) {
        Column(Modifier.padding(24.dp)) {
            Text(TITLE, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 16.dp),
                verticalArrangement = FIELD_SPACING,
            ) {
                AboutFields(form, focus)
                InstrumentList(form, focus)
                SignFields(form)
                TempoFields(form, focus, create)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Cancel") }
                Button(onClick = create, modifier = Modifier.padding(start = 8.dp)) { Text(CREATE) }
            }
        }
    }
}

/** Where focus goes in the form: the title when it opens, a wrong field, and the instrument list as it changes. */
internal class FormFocus {
    val title = FocusRequester()
    val speed = FocusRequester()
    val measures = FocusRequester()
    val add = FocusRequester()

    fun of(field: FormField) = when (field) {
        FormField.SPEED -> speed
        FormField.MEASURES -> measures
    }
}

/** The title and composer. */
@Composable
private fun AboutFields(form: NewScoreForm, focus: FormFocus) {
    Column(verticalArrangement = FIELD_SPACING) {
        TextField("Title", form.title, { form.title = it }, Modifier.focusRequester(focus.title), words = true)
        TextField("Composer", form.composer, { form.composer = it }, words = true)
    }
}

/** The key and time signatures. */
@Composable
private fun SignFields(form: NewScoreForm) {
    Column(verticalArrangement = FIELD_SPACING) {
        Choice(
            label = "Key signature",
            value = Signs.keyLabel(form.key),
            options = Signs.KEYS.map { key -> Option(Signs.keyLabel(key)) { form.key = key } },
        )
        Choice(
            label = "Time signature",
            value = Signs.timeLabel(form.time),
            spoken = Signs.timeSpoken(form.time),
            options = Signs.TIMES.map { time ->
                Option(Signs.timeLabel(time), Signs.timeSpoken(time)) { form.time = time }
            },
        )
    }
}

/** The tempo mark and the number of measures; Enter in the last field creates the score. */
@Composable
private fun TempoFields(form: NewScoreForm, focus: FormFocus, create: () -> Unit) {
    Column(verticalArrangement = FIELD_SPACING) {
        TextField("Tempo text, such as Allegro (optional)", form.tempoText, { form.tempoText = it }, words = true)
        TextField(
            label = "Speed, in ${form.beatName} per minute (optional)",
            value = form.speed,
            onChange = {
                form.speed = it
                form.edited(FormField.SPEED)
            },
            modifier = Modifier.focusRequester(focus.speed),
            number = true,
            error = form.error?.takeIf { it.field == FormField.SPEED }?.reason,
        )
        TextField(
            label = "Number of measures",
            value = form.measures,
            onChange = {
                form.measures = it
                form.edited(FormField.MEASURES)
            },
            modifier = Modifier.focusRequester(focus.measures),
            number = true,
            error = form.error?.takeIf { it.field == FormField.MEASURES }?.reason,
            onDone = create,
        )
    }
}

/**
 * One of the form's text fields, labelled [label], with [error] under it and given to screen readers, if what's
 * typed is wrong. A [number] field brings up the number keyboard; [onDone], if given, makes the keyboard's action
 * key finish the form.
 */
@Composable
private fun TextField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    words: Boolean = false,
    error: String? = null,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            capitalization = if (words) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onDone = onDone?.let { { it() } }),
        modifier = modifier
            .fillMaxWidth()
            .semantics { error?.let { error(it) } },
    )
}

/** What the form is called, as shown and as screen readers announce it when it opens. */
private const val TITLE = "New score"

/** The button that makes the score. */
internal const val CREATE = "Create score"

/** The space between fields. */
private val FIELD_SPACING = Arrangement.spacedBy(16.dp)

/** Rows line up their contents in the middle. */
internal val CENTRE = Alignment.CenterVertically
