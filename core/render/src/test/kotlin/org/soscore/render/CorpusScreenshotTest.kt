package org.soscore.render

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.res.ResourcesCompat
import com.dropbox.differ.SimpleImageComparator
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.soscore.layout.ScoreLayouter
import org.soscore.musicxml.MusicXmlReader

/**
 * Draws every page of every file in the MusicXML test suite and compares it with the reference image in
 * `src/test/screenshots`, so a layout or drawing change shows up as an image difference.
 *
 * After a change that's meant to alter the drawing, look at the differences with
 * `./gradlew :core:render:compareRoborazziDebug` (images in `build/outputs/roborazzi`), then save the new references
 * with `./gradlew :core:render:recordRoborazziDebug`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ROBOLECTRIC_SDK])
class CorpusScreenshotTest(private val name: String) {
    @Test
    fun pagesMatchTheReferenceImages() {
        val file = corpus.walk().first { it.name == name }
        val score = MusicXmlReader().read(file.inputStream().buffered()).score
        val layout = ScoreLayouter().layout(score)
        val context = RuntimeEnvironment.getApplication()
        val paints = ScorePaints(checkNotNull(ResourcesCompat.getFont(context, R.font.bravura)))
        layout.pages.forEachIndexed { index, page ->
            val width = (page.width * PIXELS_PER_SPACE).roundToInt()
            val height = (page.height * PIXELS_PER_SPACE).roundToInt()
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(android.graphics.Canvas(bitmap)),
                Size(width.toFloat(), height.toFloat()),
            ) { drawPageAlone(page, PIXELS_PER_SPACE, ScoreColors(), paints) }
            bitmap.captureRoboImage("$SCREENSHOTS/${file.nameWithoutExtension}-p${index + 1}.png", options())
        }
    }

    companion object {
        /** Large enough that a staff line is a pixel thick and accidentals are legible. */
        private const val PIXELS_PER_SPACE = 8f

        private const val SCREENSHOTS = "src/test/screenshots"

        /**
         * Edges are antialiased slightly differently on different computers, so each pixel's colour may differ a
         * little. Beyond that, any changed pixel fails the test: a symbol moved by a pixel changes pixels from
         * black to white. Built in the test, as it needs Robolectric to be running.
         */
        private fun options() = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(
                imageComparator = SimpleImageComparator(maxDistance = PIXEL_TOLERANCE),
                changeThreshold = 0f,
            ),
        )

        /** How far a pixel's colour may differ, from 0 (exactly) to 1 (black for white). */
        private const val PIXEL_TOLERANCE = 0.05f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun files(): List<String> = corpus.walk()
            .filter { it.isFile && it.extension.lowercase() in setOf("musicxml", "xml", "mxl") }
            .map { it.name }
            .sorted()
            .toList()

        private val corpus
            get() = File(checkNotNull(System.getProperty("soscore.corpus")) { "soscore.corpus isn't set" })
    }
}

/** The Android version the screenshots are drawn with. Changing it can change how text is drawn. */
internal const val ROBOLECTRIC_SDK = 36
