package org.soscore.render

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.res.ResourcesCompat
import kotlin.math.roundToInt
import org.soscore.layout.ScoreLayout

/** Small pictures of scores, for lists of them. */
object ScoreThumbnail {
    /**
     * The top of [layout]'s first page, down to the bottom of its first line of music, drawn [widthPx] pixels wide on
     * white paper: the title and the opening, as a reader would recognise the score. Null if the score has no lines.
     * Can be called off the main thread.
     */
    fun firstLine(context: Context, layout: ScoreLayout, widthPx: Int): Bitmap? {
        val page = layout.pages.firstOrNull() ?: return null
        val system = page.systems.firstOrNull() ?: return null
        val scale = widthPx / page.width
        val heightPx = ((system.bottom + MARGIN) * scale).roundToInt().coerceAtMost((page.height * scale).roundToInt())
        if (widthPx <= 0 || heightPx <= 0) return null
        val font = ResourcesCompat.getFont(context, R.font.bravura) ?: return null
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(android.graphics.Canvas(bitmap)),
            Size(widthPx.toFloat(), heightPx.toFloat()),
        ) { drawPageAlone(page, scale, ScoreColors(), ScorePaints(font)) }
        return bitmap
    }

    /** Room below the first line, in staff spaces, for what hangs below it, such as dynamics. */
    private const val MARGIN = 4f
}
