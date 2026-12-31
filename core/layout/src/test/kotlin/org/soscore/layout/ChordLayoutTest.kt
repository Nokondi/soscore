package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.Direction
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step

/** Chord symbols drawn as lead sheets set them: above the staff, on one level, the kind smaller and raised. */
class ChordLayoutTest {
    private var n = 0

    private fun note(step: Step = Step.C, octave: Int = 5, d: Duration = Duration.QUARTER) =
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(step, octave))), d)

    private fun chord(offset: Int, c: ChordSymbol) = Direction(ElementId("c${n++}"), offset, c)

    private fun score(events: List<Event>, vararg chords: Direction) = Score(
        ScoreMetadata(),
        listOf(
            Part(
                ElementId("p"),
                "Guitar",
                listOf(Measure.singleStaff(ElementId("m"), events).copy(directions = chords.toList())),
            ),
        ),
    )

    private fun page(score: Score) = ScoreLayouter().layout(score).pages.first()

    private fun owned(page: PageLayout, d: Direction) = page.items.filter { it.owner == ElementRef.DirectionRef(d.id) }

    private val q = Duration.QUARTER.ticks

    @Test
    fun `a slash chord is its root, its sign, its kind and degrees small and raised, then the bass`() {
        val c = ChordSymbol(
            ChordNote(Step.B, -1),
            ChordKind.MINOR_SEVENTH,
            degrees = listOf(ChordDegree(5, -1, DegreeChange.ALTER)),
            bass = ChordNote(Step.F),
        )
        assertEquals(
            listOf(
                ChordPiece.Words("B", false),
                ChordPiece.Accidental(-1, false),
                ChordPiece.Words("m7", true),
                ChordPiece.Accidental(-1, true),
                ChordPiece.Words("5", true),
                ChordPiece.Words("/", false),
                ChordPiece.Words("F", false),
            ),
            ChordText.pieces(c),
        )
        // The file's own text for the kind, where it gives one; no chord as N.C.
        assertEquals(
            listOf(ChordPiece.Words("C", false), ChordPiece.Words("Δ7", true)),
            ChordText.pieces(ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR_SEVENTH, "Δ7")),
        )
        assertEquals(listOf(ChordPiece.Words("N.C.", false)), ChordText.pieces(ChordSymbol(null, ChordKind.NONE)))
    }

    @Test
    fun `an inversion is drawn as the slash chord it makes, spelled from the root`() {
        fun bass(root: ChordNote, kind: ChordKind, inversion: Int) =
            ChordText.pieces(ChordSymbol(root, kind, inversion = inversion)).dropWhile {
                it !=
                    ChordPiece.Words("/", false)
            }
                .drop(1)
        assertEquals(listOf(ChordPiece.Words("E", false)), bass(ChordNote(Step.C), ChordKind.MAJOR, 1))
        assertEquals(
            listOf(ChordPiece.Words("G", false), ChordPiece.Accidental(-1, false)),
            bass(ChordNote(Step.E, -1), ChordKind.MINOR, 1),
        )
        assertEquals(
            listOf(ChordPiece.Words("C", false), ChordPiece.Accidental(1, false)),
            bass(ChordNote(Step.F, 1), ChordKind.MAJOR, 2),
        )
        assertEquals(listOf(ChordPiece.Words("F", false)), bass(ChordNote(Step.G), ChordKind.DOMINANT, 3))
        // A triad has no third inversion: it's drawn in root position.
        assertEquals(emptyList(), bass(ChordNote(Step.C), ChordKind.MAJOR, 3))
    }

    @Test
    fun `chord symbols sit above the staff, all at one level, clear of the highest note`() {
        val high = note(Step.C, 6)
        val c = chord(0, ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR))
        val g = chord(2 * q, ChordSymbol(ChordNote(Step.G), ChordKind.DOMINANT))
        val page = page(score(listOf(note(), high, note(), note()), c, g))
        val baselines = (owned(page, c) + owned(page, g)).filterIsInstance<TextItem>()
            .filter { it.size == ChordMetrics.SIZE }.map { it.y }.toSet()
        assertEquals(1, baselines.size, "one level")
        val highTop = page.hitTargets.single { it.ref == ElementRef.NoteRef(high.id, 0) }.bounds.top
        val staffTop = page.systems.single().staves.single().top
        assertTrue(baselines.single() < minOf(highTop, staffTop), "above the staff and the high C")
        // The G starts at its note.
        val gx = page.systems.single().measures.single().positions.xs[2]
        assertEquals(gx, owned(page, g).filterIsInstance<TextItem>().first().x, 0.01f)
        // Its sign is Bravura's, small and raised, after the kind's text.
        val sharp = chord(q, ChordSymbol(ChordNote(Step.F, 1), ChordKind.MINOR))
        val signs = owned(
            page(score(listOf(note(), note(), note(), note()), sharp)),
            sharp,
        ).filterIsInstance<GlyphItem>()
        assertEquals(1, signs.size)
    }

    @Test
    fun `long chord symbols on short notes are spaced so they don't touch`() {
        val names =
            List(4) { i ->
                chord(
                    i * q / 2,
                    ChordSymbol(ChordNote(Step.B, -1), ChordKind.HALF_DIMINISHED, bass = ChordNote(Step.F)),
                )
            }
        val events = List(4) { note(d = Duration.EIGHTH) } + List(2) { note() }
        val page = page(score(events, *names.toTypedArray()))
        val boxes = names.map { d ->
            val items = owned(page, d).map { it.box() }
            items.minOf { it.left } to items.maxOf { it.right }
        }
        boxes.zipWithNext().forEach { (a, b) -> assertTrue(b.first >= a.second, "$a and $b don't meet") }
    }

    @Test
    fun `a chord symbol is read after the notes at its moment, before the next`() {
        val first = note()
        val second = note()
        val c = chord(0, ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR))
        val order = ScoreLayouter().layout(score(listOf(first, second, note(), note()), c)).navigationOrder
        val i = order.indexOf(ElementRef.DirectionRef(c.id))
        assertEquals(ElementRef.NoteRef(first.id, 0), order[i - 1])
        assertEquals(ElementRef.NoteRef(second.id, 0), order[i + 1])
    }

    @Test
    fun `a chord symbol on the last note of a measure is read before its barline`() {
        val last = note(d = Duration.HALF)
        val g = chord(2 * q, ChordSymbol(ChordNote(Step.G), ChordKind.DOMINANT))
        val order = ScoreLayouter().layout(score(listOf(note(d = Duration.HALF), last), g)).navigationOrder
        val i = order.indexOf(ElementRef.DirectionRef(g.id))
        assertEquals(ElementRef.NoteRef(last.id, 0), order[i - 1])
        assertEquals(ElementRef.BarlineRef(ElementId("m"), start = false), order[i + 1])
    }
}
