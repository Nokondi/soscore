package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.NoteValue
import org.soscore.model.RestEvent
import org.soscore.model.TimeSignature

class NewScoresTest {
    @Test
    fun `the default is a piano grand staff in C major and 4-4, of 16 empty measures`() {
        val score = NewScores.piano()
        val part = score.parts.single()
        assertEquals("Piano", part.name)
        assertEquals("Pno.", part.abbreviation)
        assertEquals(2, part.staves)
        assertEquals(NewScores.MEASURES, part.measures.size)
        val first = part.measures.first()
        assertEquals(listOf(Clef.TREBLE, Clef.BASS), first.staves.map { it.clef })
        assertEquals(KeySignature.C_MAJOR, first.key)
        assertEquals(TimeSignature.FOUR_FOUR, first.time)
        assertTrue(first.directions.isEmpty())
        assertEquals(Barline.FINAL, part.measures.last().endBarline)
        assertTrue(part.measures.dropLast(1).all { it.endBarline == Barline.REGULAR })
        assertTrue(
            part.measures.drop(1).all { m ->
                m.key == null && m.time == null && m.staves.all { it.clef == null }
            },
        )
        assertTrue(part.measures.flatMap { it.staves }.all { (it.events.single() as RestEvent).fullMeasure })
    }

    @Test
    fun `a score has a part for each instrument, with its staves and clefs, the title, composer, key and time`() {
        val new = NewScore(
            title = " Sonata ",
            composer = "A. Composer",
            instruments = listOf(Instruments.VIOLA, Instruments.PIANO),
            key = KeySignature(-3),
            time = TimeSignature(3, 4),
            measures = 8,
        )
        val score = NewScores.create(new)
        assertEquals("Sonata", score.metadata.title)
        assertEquals("A. Composer", score.metadata.composer)
        assertEquals(listOf("Viola", "Piano"), score.parts.map { it.name })
        assertEquals(listOf(1, 2), score.parts.map { it.staves })
        // Played with their own instruments: General MIDI's viola and piano.
        assertEquals(listOf(41, 0), score.parts.map { it.midiProgram })
        assertEquals(Clef.ALTO, score.parts[0].measures[0].staves[0].clef)
        for (part in score.parts) {
            assertEquals(8, part.measures.size)
            assertEquals(KeySignature(-3), part.measures[0].key)
            assertEquals(TimeSignature(3, 4), part.measures[0].time)
        }
    }

    @Test
    fun `an instrument listed more than once is numbered`() {
        val new = NewScore(instruments = listOf(Instruments.VIOLIN, Instruments.VIOLIN, Instruments.CELLO))
        val parts = NewScores.create(new).parts
        assertEquals(listOf("Violin 1", "Violin 2", "Cello"), parts.map { it.name })
        assertEquals(listOf("Vln. 1", "Vln. 2", "Vc."), parts.map { it.abbreviation })
    }

    @Test
    fun `the tempo mark goes on the top part's first beat`() {
        val tempo = DirectionContent.Tempo("Allegro", Duration.QUARTER, 132)
        val new = NewScore(instruments = listOf(Instruments.FLUTE, Instruments.PIANO), tempo = tempo)
        val parts = NewScores.create(new).parts
        val mark = parts[0].measures[0].directions.single()
        assertEquals(tempo, mark.content)
        assertEquals(0, mark.offset)
        assertEquals(0, mark.staff)
        assertTrue(parts[1].measures[0].directions.isEmpty())
        assertTrue(parts[0].measures.drop(1).all { it.directions.isEmpty() })
    }

    @Test
    fun `every element has its own id`() {
        val new =
            NewScore(
                instruments = listOf(Instruments.PIANO, Instruments.VOICE),
                tempo = DirectionContent.Tempo("Lento"),
            )
        val score = NewScores.create(new, IdSource.counting())
        val ids = score.parts.flatMap { part ->
            listOf(part.id) + part.measures.flatMap { m ->
                listOf(m.id) + m.staves.flatMap { s -> s.events.map { it.id } } + m.directions.map { it.id }
            }
        }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `a tempo is counted in the time signature's beat, or a dotted beat in compound time`() {
        assertEquals(Duration.QUARTER, NewScores.beat(TimeSignature(4, 4)))
        assertEquals(Duration.QUARTER, NewScores.beat(TimeSignature(3, 4)))
        assertEquals(Duration.HALF, NewScores.beat(TimeSignature.CUT))
        assertEquals(Duration.EIGHTH, NewScores.beat(TimeSignature(3, 8)))
        assertEquals(Duration(NoteValue.QUARTER, dots = 1), NewScores.beat(TimeSignature(6, 8)))
        assertEquals(Duration(NoteValue.QUARTER, dots = 1), NewScores.beat(TimeSignature(12, 8)))
        assertEquals(Duration(NoteValue.EIGHTH, dots = 1), NewScores.beat(TimeSignature(9, 16)))
    }
}
