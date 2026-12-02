package org.soscore.app.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.soscore.layout.Descriptions

/** A heading over a group of the inspector's controls, so screen-reader users can jump between groups. */
@Composable
internal fun InspectorHeading(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleSmall,
    modifier = modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
)

/** A line of plain information. */
@Composable
internal fun InspectorText(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = modifier.padding(vertical = 4.dp))

/**
 * A choice from a list: its [label], and a field showing the [value], which opens the [options] as a menu. Screen
 * readers hear "Octave, 4, drop-down list"; [spokenValue] is the value in words when it's written with symbols.
 */
@Composable
internal fun ChoiceField(
    label: String,
    value: String,
    options: List<Option>,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier,
    spokenValue: String = value,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(6.dp)
    Column(modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = MIN_HEIGHT.dp)
                    .onFocusChanged { focused = it.isFocused }
                    .border(
                        if (focused) FOCUS_WIDTH.dp else 1.dp,
                        if (focused) colors.primary else colors.outline,
                        shape,
                    )
                    .clickable(enabled = enabled, role = Role.DropdownList) { open = true }
                    .semantics { contentDescription = Descriptions.spoken("$label, $spokenValue") }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(value, style = MaterialTheme.typography.bodyLarge)
                Text("▾", style = MaterialTheme.typography.bodyLarge)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEachIndexed { i, option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        modifier = Modifier.semantics { contentDescription = Descriptions.spoken(option.spoken) },
                        onClick = {
                            open = false
                            onChoose(i)
                        },
                    )
                }
            }
        }
    }
}

/** An on-off setting: [label] and a switch, the whole row one target, at least 48dp tall. */
@Composable
internal fun SwitchField(
    label: String,
    on: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = MIN_HEIGHT.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusOutline(focused)
            .toggleable(on, enabled = enabled, role = Role.Switch) { onToggle() }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = on, onCheckedChange = null, enabled = enabled)
    }
}

/** One choice of a few, as radio buttons under a [label]: a group, so screen readers say "1 of 3". */
@Composable
internal fun RadioField(
    label: String,
    options: List<String>,
    selected: Int?,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Column(Modifier.selectableGroup()) {
            options.forEachIndexed { i, option ->
                var focused by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = MIN_HEIGHT.dp)
                        .onFocusChanged { focused = it.isFocused }
                        .focusOutline(focused)
                        .selectable(selected == i, role = Role.RadioButton) { onChoose(i) }
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected == i, onClick = null)
                    Text(option, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

/** A button that does something to the selection, full width, outlined. */
@Composable
internal fun InspectorButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusOutline(focused),
    ) { Text(label) }
}

/** A bold outline while [focused], so keyboard focus is always plain to see. */
@Composable
private fun Modifier.focusOutline(focused: Boolean): Modifier {
    val color = MaterialTheme.colorScheme.primary
    return if (focused) border(FOCUS_WIDTH.dp, color, RoundedCornerShape(6.dp)) else this
}

private const val MIN_HEIGHT = 48
private const val FOCUS_WIDTH = 3
