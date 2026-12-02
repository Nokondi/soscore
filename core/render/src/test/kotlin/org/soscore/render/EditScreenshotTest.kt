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
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.soscore.editing.Clipboard
import org.soscore.editing.Edit
import org.soscore.editing.EditSession
import org.soscore.editing.Entry
import org.soscore.editing.InputCursor
import org.soscore.editing.Inspector
import org.soscore.editing.LengthEdits
import org.soscore.editing.MarkEdits
import org.soscore.editing.MeasureEdits
import org.soscore.editing.MoveEdits
import org.soscore.editing.NewScores
import org.soscore.editing.NoteEdits
import org.soscore.editing.Ranges
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.StemDirection
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/**
 * Each kind of edit, made to a short piano piece entered from scratch, drawn and compared with its reference image
 * in `src/test/screenshots`, so a change to how an edit comes out (rebalancing, ties, rests, signs) shows up as an
 * image difference. The piece is entered with the same edits Add mode makes: C D E F in quarters, then two tied
 * Gs and a whole note in the bass. See [CorpusScreenshotTest] for recording new references.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ROBOLECTRIC_SDK])
class EditScreenshotTest(private val name: String) {
    @Test
    fun theEditMatchesItsReferenceImage() {
        val session = piece()
        CASES.getValue(name)(session)
        val layout = ScoreLayouter().layout(session.score)
        val page = layout.pages.first()
        val context = RuntimeEnvironment.getApplication()
        val paints = ScorePaints(checkNotNull(ResourcesCompat.getFont(context, R.font.bravura)))
        // The first line of music, with the title space above it and room for marks below.
        val bottom = page.systems.first().bottom + MARGIN
        val width = (page.width * PIXELS_PER_SPACE).roundToInt()
        val height = (bottom * PIXELS_PER_SPACE).roundToInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(android.graphics.Canvas(bitmap)),
            Size(width.toFloat(), height.toFloat()),
        ) { drawPageAlone(page, PIXELS_PER_SPACE, ScoreColors(), paints) }
        bitmap.captureRoboImage("src/test/screenshots/edit-$name.png", options())
    }

    companion object {
        private const val PIXELS_PER_SPACE = 6f
        private const val MARGIN = 6f
        private const val PIXEL_TOLERANCE = 0.05f

        private fun options() = RoborazziOptions(
            compareOptions = RoborazziOptions.CompareOptions(
                imageComparator = SimpleImageComparator(maxDistance = PIXEL_TOLERANCE),
                changeThreshold = 0f,
            ),
        )

        /** The piece every case starts from, entered at the input cursor as Add mode does. */
        private fun piece(): EditSession {
            val session = EditSession(NewScores.piano(4, IdSource.counting("m")), ids = IdSource.counting())
            for (step in listOf(
                Step.C,
                Step.D,
                Step.E,
                Step.F,
            )) {
                session.enter(Entry.note(session.cursor, Duration.QUARTER, step))
            }
            repeat(2) { session.enter(Entry.note(session.cursor, Duration.HALF, Step.G)) }
            session.pick(1, 0)
            check(session.perform(NoteEdits.tieOrUntie(session.score, session.selection)).startsWith("Tied"))
            session.moveCursor(InputCursor(0, 1, 0, 0, 0))
            session.enter(Entry.note(session.cursor, Duration.WHOLE, Step.C))
            session.select(emptySet())
            return session
        }

        private fun EditSession.enter(edit: Edit) = check(perform(edit).isNotEmpty())

        /** The [i]th event of measure [m] on staff [staff], selected as a note or rest. */
        private fun EditSession.pick(m: Int, i: Int, staff: Int = 0) {
            val event = score.parts[0].measures[m].staves[staff].events[i]
            select(setOf(if (event is NoteEvent) ElementRef.NoteRef(event.id, 0) else ElementRef.EventRef(event.id)))
        }

        private fun EditSession.range(first: Int, last: Int, top: Int = 0, bottom: Int = top) =
            select(Ranges.selection(score, Ranges.range(score, first, last, top, bottom)))

        private val CASES: Map<String, (EditSession) -> Unit> = linkedMapOf(
            "entered" to { _ -> },
            "longer-ties-over" to { s -> s.pick(0, 2).also { s.perform(LengthEdits.value(NoteValue.HALF)) } },
            "shorter-leaves-rests" to { s -> s.pick(0, 0).also { s.perform(LengthEdits.value(NoteValue.EIGHTH)) } },
            "dotted" to { s -> s.pick(0, 0).also { s.perform(LengthEdits.dotOrUndot(s.score, s.selection)) } },
            "step-up" to { s -> s.pick(0, 1).also { s.perform(NoteEdits.stepUp) } },
            "sharpened" to { s -> s.pick(0, 0).also { s.perform(NoteEdits.sharpen) } },
            "to-rest" to { s -> s.pick(0, 1).also { s.perform(LengthEdits.toRest) } },
            "chord" to { s ->
                val c = s.score.parts[0].measures[0].staves[0].events[0]
                s.perform(Entry.addAt(c.id, 4))
            },
            "swapped" to { s -> s.pick(0, 0).also { s.perform(MoveEdits.swapNext) } },
            "stem-up" to { s -> s.pick(0, 0).also { s.perform(Inspector.stem(StemDirection.UP)) } },
            "clef" to { s -> s.pick(1, 0, staff = 1).also { s.perform(MarkEdits.clef(Clef.TREBLE)) } },
            "key" to { s -> s.pick(1, 0).also { s.perform(MarkEdits.key(KeySignature(-3))) } },
            "time-rebarred" to { s -> s.pick(0, 0).also { s.perform(MarkEdits.time(TimeSignature(3, 4))) } },
            "barlines" to { s ->
                s.pick(0, 0)
                s.perform(MarkEdits.barline(Barline.DOUBLE))
                s.pick(1, 0)
                s.perform(MarkEdits.startRepeat())
                s.perform(MarkEdits.barline(Barline.REPEAT_END))
            },
            "marks" to { s ->
                s.pick(0, 0)
                s.perform(MarkEdits.direction(DirectionContent.Dynamic(DynamicMark.F)))
                // A mark selected in Edit mode would be replaced, so the note is selected again.
                s.pick(0, 0)
                s.perform(MarkEdits.direction(DirectionContent.Tempo("Allegro", Duration.QUARTER, 120)))
                s.pick(0, 2)
                s.perform(MarkEdits.direction(DirectionContent.Text("dolce")))
            },
            "range-eighths" to { s -> s.range(0, 1, 0, 1).also { s.perform(LengthEdits.value(NoteValue.EIGHTH)) } },
            "inserted" to { s -> s.pick(1, 0).also { s.perform(MeasureEdits.insert()) } },
            "deleted" to { s -> s.pick(0, 0).also { s.perform(MeasureEdits.delete()) } },
            "pasted" to { s ->
                s.range(0, 1, 0, 1)
                val clip = checkNotNull(Clipboard.copy(s.score, s.selection))
                s.range(2, 2, 0, 0)
                s.perform(Clipboard.paste(clip))
            },
            "cleared" to { s -> s.range(0, 0, 0, 1).also { s.perform(MeasureEdits.clear) } },
        )

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun cases(): List<String> = CASES.keys.toList()
    }
}
