package org.soscore.render

import androidx.compose.ui.graphics.Color
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * The score's colors keep their contrast on its white paper, in light and dark mode alike, as the paper stays white.
 * The focus ring against the app's own backgrounds is checked with the app's themes, in `:app`.
 */
class ScoreContrastTest {
    private val colors = ScoreColors()
    private val paper = colors.paper

    private fun atLeast(needed: Float, front: Color, back: Color, what: String) {
        val ratio = Contrast.ratio(front, back)
        assertTrue(ratio >= needed, "$what: $ratio:1, needs $needed:1")
    }

    @Test
    fun `the paper is white`() = assertEquals(Color.White, paper)

    @Test
    fun `notes and text, plain or selected, read on the paper and on the selection's tints`() {
        val selectionBox = colors.selection.copy(alpha = SELECTION_BOX_ALPHA)
        val rangeTint = colors.selection.copy(alpha = RANGE_ALPHA)
        atLeast(Contrast.TEXT, colors.ink, paper, "ink on paper")
        atLeast(Contrast.TEXT, colors.selection, paper, "a selected symbol on paper")
        atLeast(Contrast.TEXT, colors.selection, selectionBox, "a selected symbol on its box")
        atLeast(Contrast.TEXT, colors.ink, selectionBox, "ink on a selection box")
        atLeast(Contrast.TEXT, colors.ink, rangeTint, "ink in a selected range")
    }

    @Test
    fun `outlines and marks show on the paper`() {
        atLeast(Contrast.GRAPHICS, colors.selection, paper, "a range's outline")
        atLeast(Contrast.GRAPHICS, colors.cursor, paper, "Add mode's cursor, and a placing preview's outline")
        atLeast(Contrast.GRAPHICS, colors.warning, paper, "a too-short or too-long measure's outline")
        atLeast(Contrast.GRAPHICS, colors.playing, paper, "the outline around the measure playing")
        atLeast(Contrast.GRAPHICS, colors.playing, colors.selection.copy(alpha = RANGE_ALPHA), "it, in a range")
    }

    @Test
    fun `the focus ring shows on the paper`() =
        atLeast(Contrast.GRAPHICS, colors.focusRing, paper, "the focus ring on paper")
}
