package org.soscore.app.editor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Play, or Stop while the score plays: one standard button, named for what it does next, with a symbol beside the
 * word that screen readers leave out. In the top bar on tablets, and beside Add and Edit at the bottom on phones, so
 * it's never in a menu. `Space` does the same from the score.
 */
@Composable
internal fun PlayButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onClick, modifier = modifier) {
        Text(if (playing) "■" else "▶", Modifier.clearAndSetSemantics {})
        Spacer(Modifier.width(6.dp))
        Text(if (playing) "Stop" else "Play")
    }
}
