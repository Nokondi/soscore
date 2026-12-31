package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.soscore.editing.Edit
import org.soscore.editing.EditResult
import org.soscore.editing.Inspection
import org.soscore.editing.Inspector
import org.soscore.editing.LengthEdits
import org.soscore.editing.MarkEdits
import org.soscore.editing.MeasureEdits
import org.soscore.editing.NoteEdits
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.KeyNames
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.StemDirection
import org.soscore.model.Step

/** What the inspector shows: the selection's [inspection], in words [description], and if it's [removable]. */
internal class InspectorModel(val inspection: Inspection?, val description: String, val removable: Boolean)

/**
 * What the inspector's controls do: make an edit, or one chosen when it's made, put a sign, and hide the panel; and
 * give the score keyboard focus, when the focused control goes.
 */
internal class InspectorActions(
    val edit: (Edit) -> Unit,
    val chosen: (EditChoice) -> Unit,
    val sign: (SignKind, SignChoice) -> Unit,
    val hide: () -> Unit,
    val focusScore: () -> Unit = {},
    /** Opens the lyrics field at the selected note. */
    val lyrics: () -> Unit = {},
    /** Opens the chord symbols field at the selected note or rest. */
    val chords: () -> Unit = {},
)

/**
 * The inspector, down the right of the score: what's selected, in words, and its properties as standard controls
 * (drop-down lists, switches and radio buttons), each labelled for screen readers and outlined boldly while it has
 * keyboard focus. Every change is an edit, so it can be undone, and the status line says what was done.
 */
@Composable
internal fun InspectorPanel(
    model: InspectorModel,
    actions: InspectorActions,
    modifier: Modifier = Modifier,
    beside: Boolean = true,
) {
    // Beside the score in wide windows; below it, as wide as the window, in narrow ones, where it may take part of
    // the height and scrolls beyond that.
    val size = if (beside) {
        Modifier.width(WIDTH.dp).fillMaxHeight()
    } else {
        Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * BELOW_HEIGHT).dp)
    }
    Surface(modifier.then(size), tonalElevation = 2.dp) {
        InspectorContent(model, actions)
    }
}

@Composable
private fun InspectorContent(model: InspectorModel, actions: InspectorActions) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Inspector",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = actions.hide, Modifier.trackFocus(actions.focusScore) {}) { Text("Hide") }
        }
        val inspection = model.inspection
        if (inspection == null) {
            InspectorText("Nothing selected. Select a symbol to see and change its properties.")
        } else {
            InspectorText(Descriptions.spoken(model.description).replaceFirstChar { it.uppercase() })
            Properties(inspection, actions)
            if (model.removable) InspectorButton("Remove", { actions.edit(MarkEdits.remove) }, actions.focusScore)
        }
    }
}

@Composable
private fun Properties(inspection: Inspection, actions: InspectorActions) = when (inspection) {
    is Inspection.OfNote -> NoteProperties(inspection, actions)

    is Inspection.OfGrace -> GraceProperties(inspection, actions)

    is Inspection.OfLyric -> LyricProperties(inspection, actions)

    is Inspection.OfChord -> ChordProperties(inspection, actions)

    is Inspection.OfRest -> RestProperties(inspection, actions)

    is Inspection.OfRange -> RangeProperties(inspection, actions)

    is Inspection.OfClef -> SignField("Clef", Descriptions.clef(inspection.clef), SignKind.CLEF, actions)

    is Inspection.OfKey -> SignField("Key signature", KeyNames.of(inspection.key), SignKind.KEY, actions)

    is Inspection.OfTime -> {
        val spoken = Descriptions.time(inspection.time).removePrefix("time signature, ")
        SignField("Time signature", spoken, SignKind.TIME, actions)
    }

    is Inspection.OfBarline -> SignField("Barline", barlineName(inspection), SignKind.BARLINE, actions)

    is Inspection.OfDirection -> DirectionProperties(inspection.content, actions)

    Inspection.Other -> InspectorText("It has no properties to change here.")
}

/** The inspector's controls: edits to the selection, signs from the palette's lists, and hiding it. */
internal fun inspectorActions(viewModel: EditorViewModel, focusScore: () -> Unit) = InspectorActions(
    edit = viewModel.editing::edit,
    chosen = viewModel.editing::chosen,
    // The inspector shows the selection, so its signs change the selection in Add mode as in Edit mode.
    sign = viewModel.signs::chooseForSelection,
    hide = { viewModel.notices.toggleInspector(shown = true) },
    focusScore = focusScore,
    lyrics = viewModel.lyrics::open,
    // At the selection the inspector shows, in Add mode too, rather than at the input cursor.
    chords = { viewModel.chords.open(atSelection = true) },
)

/** What the inspector shows of [state]'s selection. */
@Composable
internal fun rememberInspectorModel(state: EditorUiState, describe: (ElementRef) -> String): InspectorModel =
    remember(state.score, state.selection) {
        InspectorModel(
            Inspector.of(state.score, state.selection),
            state.selection.firstOrNull()?.let(describe).orEmpty(),
            MarkEdits.available(state.score, state.selection).isNotEmpty(),
        )
    }

/** The inspector's width, in dp: room for its controls at the usual font size. */
private const val WIDTH = 300

/** `Ctrl+I` shows or hides the inspector, which is [shown] now, with [toggle]. Returns whether the key was used. */
internal fun inspectorKey(event: KeyEvent, shown: Boolean, toggle: (Boolean) -> Unit): Boolean {
    val used = event.type == KeyEventType.KeyDown && event.isCtrlPressed && !event.isShiftPressed &&
        event.key == Key.I
    if (used) toggle(shown)
    return used
}

/** The inspector beside the score, while it's [shown]. */
internal fun inspectorSlot(
    shown: Boolean,
    model: InspectorModel,
    actions: InspectorActions,
): @Composable (Boolean) -> Unit = { beside -> if (shown) InspectorPanel(model, actions, beside = beside) }

/** How much of a narrow window's height the inspector below the score may take; beyond that it scrolls. */
private const val BELOW_HEIGHT = 0.4f

/** One option of a [ChoiceField]: [label] as shown, [spoken] as screen readers say it. */
internal class Option(val label: String, val spoken: String = label)

internal fun barlineName(b: Inspection.OfBarline): String = when {
    b.startRepeat -> "Start repeat"

    else -> when (b.barline) {
        Barline.REGULAR -> "Plain barline"
        Barline.DOUBLE -> "Double barline"
        Barline.FINAL -> "Final barline"
        Barline.REPEAT_END -> "End repeat"
    }
}
