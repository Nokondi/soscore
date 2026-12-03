package org.soscore.app.editor

import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import org.soscore.editing.Edits
import org.soscore.editing.LengthEdits
import org.soscore.editing.NoteEdits
import org.soscore.editing.SelectionSummary
import org.soscore.model.NoteValue
import org.soscore.model.Pitch

/**
 * The palette beside the [score]: down the left on tablets, across the bottom in narrow windows, such as a phone held
 * upright. It shows what Add mode enters, or what's selected in Edit mode.
 */
@Composable
internal fun WithPalette(
    state: EditorUiState,
    actions: PaletteActions,
    modifier: Modifier = Modifier,
    inspector: @Composable (wide: Boolean) -> Unit = {},
    score: @Composable () -> Unit,
) {
    val selected = remember(state.score, state.selection) { Edits.summary(state.score, state.selection) }
    val palette = PaletteState.of(state, selected)
    val across = LocalConfiguration.current.screenWidthDp < WIDE_DP
    // Beside the score or below it: the same panel, keeping its state when the window changes width. Made once, and
    // showing whichever inspector is the latest: the editor makes a new one each time it's redrawn, and a new panel
    // for each would throw away the inspector's focus, scroll position and text not yet entered.
    val latest by rememberUpdatedState(inspector)
    val panel = remember { movableContentOf<Boolean> { beside -> latest(beside) } }
    Column(modifier) {
        Row(Modifier.weight(1f)) {
            if (!across) Palette(palette, actions, across = false)
            Box(Modifier.weight(1f)) { score() }
            if (!across) panel(true)
        }
        if (across) {
            // Below the score, as wide as the window, as there's no room beside it.
            panel(false)
            Palette(palette, actions, across = true)
        }
    }
}

/** Window widths, in dp, from which the palette goes down the left rather than across the bottom. */
internal const val WIDE_DP = 600

/**
 * The palette across the bottom of a narrow window: Add and Edit mode and [play], as the top bar has no room for them,
 * and the buttons, on one row scrolled sideways until they're expanded into rows that show every one at once. The
 * "Palette" button beside the modes expands and collapses them, and says which they are.
 */
@Composable
internal fun Across(
    adding: Boolean,
    setMode: (EditMode) -> Unit,
    groups: @Composable () -> Unit,
    play: @Composable () -> Unit = {},
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val toggle = { expanded = !expanded }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * EXPANDED_HEIGHT).dp
    Column(Modifier.padding(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeToggle(if (adding) EditMode.ADD else EditMode.EDIT, setMode, Modifier.weight(1f, fill = false))
            play()
            PaletteButton(
                "Palette",
                selected = expanded,
                enabled = true,
                modifier = Modifier
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "collapse" else "expand",
                        onClick = toggle,
                    )
                    .semantics {
                        stateDescription = if (expanded) "expanded" else "collapsed"
                        if (expanded) collapse { toggle().let { true } } else expand { toggle().let { true } }
                    },
            ) { Text(if (expanded) "▾" else "▴", style = MaterialTheme.typography.titleLarge) }
        }
        // Scrolled sideways, with all the width it wants, the buttons stay on one row; expanded, they wrap.
        val down = rememberScrollState()
        val sideways = rememberScrollState()
        val scrolling = if (expanded) {
            Modifier.heightIn(max = maxHeight).verticalScroll(down)
        } else {
            Modifier.horizontalScroll(sideways)
        }
        FlowRow(scrolling, itemVerticalAlignment = Alignment.CenterVertically) { groups() }
    }
}

/** How much of the window's height the expanded palette may take; beyond that it scrolls. */
private const val EXPANDED_HEIGHT = 0.5f
