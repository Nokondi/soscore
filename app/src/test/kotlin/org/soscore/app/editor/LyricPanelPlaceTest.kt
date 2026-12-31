package org.soscore.app.editor

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.test.assertEquals
import org.junit.Test
import org.soscore.layout.Rect

/** Where the lyrics panel goes: whole within the score view, below its note, or above it where there's no room. */
class LyricPanelPlaceTest {
    private val area = IntSize(1000, 800)
    private val panel = IntSize(400, 300)

    private fun place(note: Rect?, size: IntSize = panel) = lyricPanelPlace(note, size, area, INSET, GAP)

    @Test
    fun `below its note where it fits, starting a little left of it`() {
        assertEquals(IntOffset(90, 210), place(Rect(100f, 150f, 120f, 200f)))
    }

    @Test
    fun `above its note near the bottom of the view, so none of it is cut off`() {
        // 600 + 10 + 300 would end past 800: it goes above, ending 10 above the note.
        assertEquals(IntOffset(90, 240), place(Rect(100f, 550f, 120f, 600f)))
    }

    @Test
    fun `as low as it fits where there's room neither below nor above, and never past the view's edges`() {
        // A tall chord in the middle of the view: 300 fits neither below it (from 510) nor above it (to 290).
        assertEquals(500, place(Rect(100f, 300f, 120f, 500f)).y)
        // At the right edge, it's moved left to fit; at the left, it starts at the edge.
        assertEquals(600, place(Rect(980f, 100f, 995f, 120f)).x)
        assertEquals(0, place(Rect(2f, 100f, 15f, 120f)).x)
        // Taller than the view (measured to its height, and scrolled within): at the top, whole.
        assertEquals(0, place(Rect(100f, 700f, 120f, 750f), IntSize(400, 800)).y)
        // A note that isn't shown: at the top left.
        assertEquals(IntOffset(0, 0), place(null))
    }

    @Test
    fun `the chord symbols field goes above its moment where it fits, else below`() {
        fun above(note: Rect) = lyricPanelPlace(note, panel, area, INSET, GAP, aboveFirst = true)
        // 500 - 10 - 300: above, ending 10 above the note.
        assertEquals(IntOffset(90, 190), above(Rect(100f, 500f, 120f, 550f)))
        // Near the top of the view there's no room above: below, from 10 under the note.
        assertEquals(IntOffset(90, 210), above(Rect(100f, 150f, 120f, 200f)))
    }

    private companion object {
        const val INSET = 10
        const val GAP = 10
    }
}
