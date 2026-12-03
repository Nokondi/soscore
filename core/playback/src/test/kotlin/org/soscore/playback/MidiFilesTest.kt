package org.soscore.playback

import java.io.ByteArrayInputStream
import javax.sound.midi.MetaMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Sequence
import javax.sound.midi.ShortMessage
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.LongScore
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/**
 * The MIDI files a score is played from: read back with Java's own MIDI reader, so they're files any MIDI program
 * takes, holding the score's notes, instruments, tempo and time.
 */
class MidiFilesTest {
    private var ids = 0

    private fun id() = ElementId("e${ids++}")

    private fun note(step: Step, d: Duration = Duration.QUARTER) = NoteEvent(id(), listOf(Note(Pitch(step, 4))), d)

    private fun part(name: String, program: Int? = null, vararg measures: Measure) =
        Part(id(), name, measures.toList(), midiProgram = program)

    private fun read(bytes: ByteArray): Sequence = MidiSystem.getSequence(ByteArrayInputStream(bytes))

    private fun Sequence.shorts(track: Int) = (0 until tracks[track].size()).map { tracks[track].get(it) }
        .mapNotNull { e -> (e.message as? ShortMessage)?.let { e.tick to it } }

    private fun Sequence.metas(track: Int, type: Int) = (0 until tracks[track].size()).map { tracks[track].get(it) }
        .mapNotNull { e -> (e.message as? MetaMessage)?.takeIf { it.type == type }?.let { e.tick to it.data } }

    private val q = Timeline.TICKS_PER_QUARTER

    /** Where a note [length] long from [start] ends sounding: a tenth short, at most a 32nd note. */
    private fun ends(start: Int, length: Int) = (start + length - minOf(length / 10, q / 8)).toLong()

    @Test
    fun `a score is a type 1 file, with a track for its tempo and time, and one for each part with its notes`() {
        val ninety = Direction(id(), 0, DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = 90))
        val notes = listOf(note(Step.C), note(Step.D), note(Step.E, Duration.HALF))
        val m = Measure.singleStaff(id(), notes, time = TimeSignature(3, 4)).copy(directions = listOf(ninety))
        val whole = Measure.singleStaff(id(), listOf(note(Step.C, Duration.WHOLE)))
        val score = Score(ScoreMetadata(title = "Song"), listOf(part("Flute", null, m), part("Piano", 0, whole)))
        val sequence = read(MidiFiles.write(score))
        assertEquals(Sequence.PPQ, sequence.divisionType)
        assertEquals(q, sequence.resolution)
        assertEquals(3, sequence.tracks.size)
        // Tempo: 90 quarters a minute is 666,667 microseconds a quarter; time: 3/4.
        val tempo = sequence.metas(0, 0x51).single()
        assertEquals(0L, tempo.first)
        assertEquals(666_667, tempo.second.fold(0) { a, b -> (a shl 8) or (b.toInt() and 0xFF) })
        assertEquals(listOf(3, 2), sequence.metas(0, 0x58).single().second.take(2).map { it.toInt() })
        assertEquals("Song", String(sequence.metas(0, 0x03).single().second))
        // The flute's notes, on channel 1 with the flute's instrument (by its name), each a little short.
        val flute = sequence.shorts(1)
        assertEquals(ShortMessage.PROGRAM_CHANGE to 73, flute.first().second.command to flute.first().second.data1)
        val ons = flute.filter { it.second.command == ShortMessage.NOTE_ON && it.second.data2 > 0 }
        assertEquals(listOf(0L to 60, q.toLong() to 62, 2L * q to 64), ons.map { it.first to it.second.data1 })
        assertTrue(ons.all { it.second.channel == 0 && it.second.data2 == 80 })
        val offs = flute.filter { it.second.command == ShortMessage.NOTE_OFF }
        assertEquals(listOf(ends(0, q), ends(q, q), ends(2 * q, 2 * q)), offs.map { it.first })
        // The piano on its own channel, as its part says.
        val piano = sequence.shorts(2)
        assertEquals(1, piano.first().second.channel)
        assertEquals(0, piano.first().second.data1)
        // The file lasts its measures: one of 4/4 would be 4 quarters, but the first part's 3/4 rules.
        assertEquals(score.let { Timelines.of(it).length.toLong() }, sequence.tickLength)
    }

    @Test
    fun `a note repeated at once ends before it starts again`() {
        val m = Measure.singleStaff(id(), listOf(note(Step.C), note(Step.C), note(Step.C, Duration.HALF)))
        val shorts = read(MidiFiles.write(Score(ScoreMetadata(), listOf(part("Oboe", null, m))))).shorts(1)
        val atSecond = shorts.filter { it.first == ends(0, q) || it.first == q.toLong() }.map { it.second.command }
        assertEquals(listOf(ShortMessage.NOTE_OFF, ShortMessage.NOTE_ON), atSecond)
    }

    @Test
    fun `parts take a channel each, leaving out the drums' channel 10`() {
        assertEquals((0..8).toList() + (10..15).toList(), (0 until 15).map { MidiFiles.channelFor(it) })
        assertEquals(0, MidiFiles.channelFor(15))
    }

    @Test
    fun `a part plays its own instrument, or one its name suggests, or a piano`() {
        assertEquals(52, GeneralMidi.programFor(part("Flute", 52)))
        assertEquals(40, GeneralMidi.byName("Violin 2"))
        assertEquals(42, GeneralMidi.byName("Violoncello"))
        assertEquals(41, GeneralMidi.byName("Viola"))
        assertEquals(65, GeneralMidi.byName("Alto Saxophone"))
        assertEquals(70, GeneralMidi.byName("Contrabassoon"))
        assertEquals(43, GeneralMidi.byName("Double Bass"))
        assertEquals(69, GeneralMidi.byName("English Horn"))
        assertEquals(60, GeneralMidi.byName("Horn in F"))
        assertEquals(52, GeneralMidi.byName("Soprano"))
        assertEquals(57, GeneralMidi.byName("Tenor Trombone"))
        assertNull(GeneralMidi.byName("Bass"))
        assertEquals(GeneralMidi.PIANO, GeneralMidi.programFor(part("Theremin")))
    }

    @Test
    fun `the 50-page score is a file Java reads whole, every note in it`() {
        val score = LongScore.create()
        val timeline = Timelines.of(score)
        val sequence = read(MidiFiles.write(score, timeline))
        val ons = (1 until sequence.tracks.size).sumOf { t ->
            sequence.shorts(t).count { it.second.command == ShortMessage.NOTE_ON }
        }
        assertEquals(timeline.notes.size, ons)
        assertEquals(timeline.length.toLong(), sequence.tickLength)
    }
}
