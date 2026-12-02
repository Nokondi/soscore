package org.soscore.app.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

/**
 * The context menu, opened at [menu]'s place on the score view: a standard dropdown, so screen readers announce it
 * as a menu, the arrow keys move through its items and Escape closes it. Choosing an item closes it and does it;
 * items that can't be used are there but disabled, so the menu is the same shape every time.
 */
@Composable
internal fun ContextMenuView(menu: ContextMenu, items: List<MenuItem>, onClose: () -> Unit) {
    Box(Modifier.offset { IntOffset(menu.x.roundToInt(), menu.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onClose) {
            for (item in items) {
                DropdownMenuItem(
                    text = { Text(item.label) },
                    enabled = item.enabled,
                    onClick = {
                        onClose()
                        item.run()
                    },
                )
            }
        }
    }
}
