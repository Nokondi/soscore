package org.soscore.app.newscore

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.soscore.app.library.focusOutline
import org.soscore.editing.Instrument
import org.soscore.editing.Instruments
import org.soscore.layout.Descriptions

/**
 * A choice from a list: a field showing its [label] and [value], which opens the list as a standard menu. Screen
 * readers hear it as a drop-down list, "Key signature, D major or B minor: 2 sharps"; the arrow keys move through
 * the menu and Escape closes it.
 */
@Composable
internal fun Choice(label: String, value: String, options: List<Option>, spoken: String = value) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    Box {
        Row(
            verticalAlignment = CENTRE,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .then(focusOutline(focused, shape))
                .clip(shape)
                .onFocusChanged { focused = it.isFocused }
                .clickable(role = Role.DropdownList, onClickLabel = "choose") { open = true }
                .semantics { contentDescription = Descriptions.spoken("$label, $spoken") }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium)
                Text(value, style = MaterialTheme.typography.bodyLarge)
            }
            Text("▾", style = MaterialTheme.typography.titleMedium)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in options) {
                DropdownMenuItem(
                    text = { Text(option.label) },
                    modifier = Modifier.semantics { contentDescription = Descriptions.spoken(option.spoken) },
                    onClick = {
                        option.choose()
                        open = false
                    },
                )
            }
        }
    }
}

/**
 * The instruments, from the top: each with buttons to move it up or down or take it off, and "Add instrument" below.
 * The list is summed up in a live region, so screen readers hear what's added, moved or taken off. Focus stays with
 * an instrument as it moves, and goes to "Add instrument" when one is taken off.
 */
@Composable
internal fun InstrumentList(form: NewScoreForm, focus: FormFocus) {
    // Where focus goes once the list has changed: a moved instrument's other button, at the top or bottom.
    var refocus by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    Column {
        Text("Instruments", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(
            form.summary.replace("​", ""),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = form.summary
            },
        )
        val names = form.names
        form.instruments.forEachIndexed { i, entry ->
            key(entry.id) {
                val up = remember { FocusRequester() }
                val down = remember { FocusRequester() }
                LaunchedEffect(refocus) {
                    val (id, by) = refocus ?: return@LaunchedEffect
                    if (id == entry.id) {
                        (if (by < 0) down else up).requestFocus()
                        refocus = null
                    }
                }
                InstrumentRow(
                    name = names[i],
                    clefs = clefs(entry.instrument),
                    canMoveUp = i > 0,
                    canMoveDown = i < form.instruments.lastIndex,
                    canRemove = form.instruments.size > 1,
                    up = up,
                    down = down,
                    onMove = { by ->
                        val to = i + by
                        form.move(i, by)
                        // The button just pressed is disabled at the top or bottom, so focus goes to the other one.
                        if (to == 0 || to == form.instruments.lastIndex) refocus = entry.id to by
                    },
                    onRemove = {
                        form.remove(i)
                        focus.add.requestFocus()
                    },
                )
            }
        }
        AddInstrument(focus.add, form::add)
    }
}

/** One instrument of the list, [name]d, with its staves' [clefs], and its buttons. */
@Composable
private fun InstrumentRow(
    name: String,
    clefs: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    up: FocusRequester,
    down: FocusRequester,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = CENTRE, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(clefs, style = MaterialTheme.typography.bodySmall)
        }
        RowButton("Move up", name, canMoveUp, { onMove(-1) }, Modifier.focusRequester(up))
        RowButton("Move down", name, canMoveDown, { onMove(1) }, Modifier.focusRequester(down))
        RowButton("Remove", name, canRemove, onRemove)
    }
}

/**
 * A button of an instrument's row: [label] as shown, and "[label], [name]" to screen readers and voice control.
 * Where it can't be used (Move up on the first instrument, Remove on the only one), it's left out rather than
 * dimmed, so every label shown is one that works and reads clearly; its space is kept, so the rows' buttons line up.
 */
@Composable
private fun RowButton(
    label: String,
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = if (enabled) {
            modifier.semantics { contentDescription = "$label, $name" }
        } else {
            modifier.alpha(0f).clearAndSetSemantics {}
        },
    ) { Text(label) }
}

/** "Add instrument", which opens the list of instruments as a menu. */
@Composable
private fun AddInstrument(requester: FocusRequester, onAdd: (Instrument) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(top = 8.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.focusRequester(requester)) {
            Text("Add instrument")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (instrument in Instruments.ALL) {
                val clefs = clefs(instrument)
                DropdownMenuItem(
                    text = { Text("${instrument.name} ($clefs)") },
                    modifier = Modifier.semantics { contentDescription = "${instrument.name}, $clefs" },
                    onClick = {
                        onAdd(instrument)
                        open = false
                    },
                )
            }
        }
    }
}

/** An instrument's staves, by clef: "treble clef", "treble and bass clefs". */
internal fun clefs(instrument: Instrument): String {
    val names = instrument.clefs.map { it.name.lowercase() }
    return if (names.size == 1) "${names.single()} clef" else names.joinToString(" and ") + " clefs"
}
