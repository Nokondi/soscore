package org.soscore.app.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke

/** An arpeggio, for its panel's palette button: a wavy line, upright, as it's drawn beside a chord. */
@Composable
internal fun ArpeggioIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(ICON)) {
        val x = size.width / 2
        val top = size.height * ENDS
        val bottom = size.height * (1 - ENDS)
        val half = (bottom - top) / HALF_WAVES
        val path = Path().apply {
            moveTo(x, bottom)
            for (i in 0 until HALF_WAVES) {
                val side = if (i % 2 == 0) 1 else -1
                val y = bottom - i * half
                quadraticTo(x + side * size.width * SWING, y - half / 2, x, y - half)
            }
        }
        drawPath(path, color, style = Stroke(width = TIE_WIDTH.toPx()))
    }
}

/** The icon's shape: where its ends are, as fractions of its height; its half-waves; how far it swings. */
private const val ENDS = 0.1f
private const val HALF_WAVES = 6
private const val SWING = 0.2f
