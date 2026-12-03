package org.soscore.render

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance

/**
 * Color contrast as WCAG 2 measures it: from 1 (the same) to 21 (black on white). Text needs 4.5:1 against what's
 * behind it, and other things that must be seen, such as outlines and focus rings, 3:1.
 */
object Contrast {
    /** Text, and symbols read like text, such as notes. */
    const val TEXT = 4.5f

    /** Outlines, focus rings, icons, and other things that must be seen. */
    const val GRAPHICS = 3f

    /** The contrast between [a] and [b]. A see-through color is first laid over the other. */
    fun ratio(a: Color, b: Color): Float {
        val back = b.compositeOver(Color.White)
        val front = a.compositeOver(back)
        val (light, dark) = listOf(front.luminance(), back.luminance()).sortedDescending()
        return (light + LUMINANCE_OFFSET) / (dark + LUMINANCE_OFFSET)
    }

    private const val LUMINANCE_OFFSET = 0.05f
}
