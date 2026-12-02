package org.soscore.editing

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.StemDirection
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.musicxml.MusicXmlReader
import org.soscore.musicxml.MusicXmlWriter

/**
 * What the editor makes survives saving: a piece entered and changed with every kind of edit is written as MusicXML,
 * plain and compressed, and read back the same, apart from its elements' identities.
 */
class SavedEditsTest {
    private fun EditSession.enter(edit: Edit) = check(perform(edit).isNotEmpty())

    private fun EditSession.pick(m: Int, i: Int, staff: Int = 0) {
        val event = score.parts[0].measures[m].staves[staff].events[i]
        select(setOf(if (event is NoteEvent) ElementRef.NoteRef(event.id, 0) else ElementRef.EventRef(event.id)))
    }

    /** A piece with everything the editor can make. */
    private fun piece(): Score {
        val s = EditSession(NewScores.piano(4, IdSource.counting("m")), ids = IdSource.counting())
        for (step in listOf(Step.C, Step.D, Step.E, Step.F)) s.enter(Entry.note(s.cursor, Duration.QUARTER, step))
        repeat(2) { s.enter(Entry.note(s.cursor, Duration.HALF, Step.G)) }
        s.moveCursor(InputCursor(0, 1, 0, 0, MIDDLE_LINE))
        s.enter(Entry.note(s.cursor, Duration.WHOLE, Step.C))
        s.pick(1, 0)
        s.perform(NoteEdits.tieOrUntie(s.score, s.selection))
        s.pick(0, 0)
        s.perform(NoteEdits.sharpen)
        s.perform(LengthEdits.dotOrUndot(s.score, s.selection))
        s.perform(Entry.addAt(s.score.parts[0].measures[0].staves[0].events[0].id, 2))
        s.pick(0, 1)
        // A stem the other way than the rule would draw it: saved, and kept when read.
        s.perform(Inspector.stem(StemDirection.UP))
        s.perform(MarkEdits.direction(DirectionContent.Dynamic(DynamicMark.MP)))
        s.pick(0, 1)
        s.perform(MarkEdits.direction(DirectionContent.Tempo("Andante", Duration(NoteValue.QUARTER, 1), 60)))
        s.pick(0, 2)
        s.perform(MarkEdits.direction(DirectionContent.Text("dolce")))
        s.pick(1, 0)
        s.perform(MarkEdits.key(KeySignature(-2)))
        s.pick(1, 0, staff = 1)
        s.perform(MarkEdits.clef(Clef.TREBLE))
        s.pick(1, 0)
        s.perform(MarkEdits.startRepeat())
        s.perform(MarkEdits.barline(Barline.REPEAT_END))
        s.pick(2, 0)
        s.perform(MarkEdits.time(TimeSignature(3, 4)))
        s.pick(3, 0)
        s.perform(MeasureEdits.insert())
        s.pick(0, 0)
        s.perform(MarkEdits.barline(Barline.DOUBLE))
        check(MeasureCheck.problems(s.score).isEmpty())
        return s.score
    }

    private fun roundTrip(score: Score, compressed: Boolean): Score {
        val out = ByteArrayOutputStream()
        if (compressed) MusicXmlWriter().writeCompressed(score, out) else MusicXmlWriter().write(score, out)
        val result = MusicXmlReader().read(out.toByteArray().inputStream())
        assertEquals(emptyList(), result.warnings.map { it.message })
        return result.score
    }

    @Test
    fun `an edited piece is read back as it was saved, plain and compressed`() {
        val score = piece()
        assertEquals(score.renumbered(), roundTrip(score, compressed = false).renumbered())
        assertEquals(score.renumbered(), roundTrip(score, compressed = true).renumbered())
    }

    @Test
    fun `saving what was read back gives the same score again`() {
        val once = roundTrip(piece(), compressed = false)
        assertEquals(once.renumbered(), roundTrip(once, compressed = false).renumbered())
    }

    /** The same score with every element's identity a number, in order, so scores can be compared. */
    private fun Score.renumbered(): Score {
        var n = 0
        fun next() = ElementId("${n++}")
        fun Event.renumbered(): Event = when (this) {
            is NoteEvent -> copy(id = next())
            is RestEvent -> copy(id = next())
        }
        return copy(
            parts = parts.map { part ->
                part.copy(
                    id = next(),
                    measures = part.measures.map { m ->
                        m.copy(
                            id = next(),
                            staves = m.staves.map { s -> s.copy(events = s.events.map { it.renumbered() }) },
                            directions = m.directions.map { it.copy(id = next()) },
                        )
                    },
                )
            },
        )
    }
}
