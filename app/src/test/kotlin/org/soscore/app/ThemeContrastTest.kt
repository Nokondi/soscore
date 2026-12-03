package org.soscore.app

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.render.Contrast
import org.soscore.render.ScoreColors

/**
 * Every color pair soscore's own controls rely on has enough contrast, light and dark: in the colors Android takes
 * from the wallpaper (the defaults here) and in Material's own, which Android 11 and older use. Text needs 4.5:1, and
 * focus outlines, field outlines and the palette's selected buttons 3:1. Material's color roles are built to keep
 * these pairs apart for any wallpaper.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeContrastTest {
    private val schemes: List<Pair<String, ColorScheme>> by lazy {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        listOf(
            "wallpaper light" to soscoreColors(context, dark = false),
            "wallpaper dark" to soscoreColors(context, dark = true),
            "Material light" to lightColorScheme(),
            "Material dark" to darkColorScheme(),
        )
    }

    private val failures = mutableListOf<String>()

    private fun atLeast(needed: Float, front: Color, back: Color, what: String) {
        val ratio = Contrast.ratio(front, back)
        if (ratio < needed) failures += "$what: ${"%.2f".format(ratio)}:1, needs $needed:1"
    }

    @Test
    fun `soscore's controls have enough contrast in every theme`() {
        for ((theme, c) in schemes) {
            // The palette, inspector and status line sit on a surface raised 2dp, which Material tints.
            val raised = c.surfaceColorAtElevation(2.dp)
            // Text: the score's surroundings, the controls' labels, the notices and the status line.
            atLeast(Contrast.TEXT, c.onBackground, c.background, "$theme: text on the background")
            atLeast(Contrast.TEXT, c.onSurface, c.surface, "$theme: text on a surface")
            atLeast(Contrast.TEXT, c.onSurface, raised, "$theme: text on the palette, inspector and status line")
            atLeast(Contrast.TEXT, c.onSurfaceVariant, c.surface, "$theme: secondary text")
            atLeast(Contrast.TEXT, c.primary, c.surface, "$theme: text buttons")
            atLeast(Contrast.TEXT, c.primary, raised, "$theme: the inspector's text buttons")
            atLeast(Contrast.TEXT, c.onSecondaryContainer, c.secondaryContainer, "$theme: a notice above the score")
            // Focus outlines drawn by soscore: Library cards, the palette, the inspector, the New Score form.
            atLeast(Contrast.GRAPHICS, c.primary, c.background, "$theme: a Library card's focus outline")
            atLeast(Contrast.GRAPHICS, c.primary, raised, "$theme: a palette or inspector focus outline")
            atLeast(Contrast.GRAPHICS, c.primary, c.surface, "$theme: a form field's focus outline")
            atLeast(Contrast.GRAPHICS, c.outline, c.surface, "$theme: a form field's outline")
            // The palette's selected buttons: filled, outlined, and their symbol on the fill.
            atLeast(Contrast.GRAPHICS, c.onSurface, c.secondaryContainer, "$theme: a selected palette symbol")
            atLeast(Contrast.GRAPHICS, c.onSecondaryContainer, raised, "$theme: a selected palette button's outline")
            atLeast(Contrast.GRAPHICS, c.onSurface, raised, "$theme: a palette symbol")
            // The score's focus ring is drawn on the background around the pages.
            atLeast(Contrast.GRAPHICS, ScoreColors().focusRing, c.background, "$theme: the score's focus ring")
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }
}
