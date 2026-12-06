package org.soscore.playback

import java.io.ByteArrayInputStream
import javax.sound.midi.MetaMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Sequence
import javax.sound.midi.ShortMessage
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.soscore.model.Articulation
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.LongScore
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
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

    private fun tempo(beat: Duration, perMinute: Int, at: Int = 0) =
        Direction(id(), at, DirectionContent.Tempo(beat = beat, perMinute = perMinute))

    /** A score of two 4/4 measures of [measureTempos] (one each, or none), and how long its file and timeline last. */
    private fun lengths(vararg measureTempos: Direction?): Triple<Sequence, Long, Long> {
        val measures = measureTempos.mapIndexed { i, t ->
            Measure.singleStaff(
                id(),
                listOf(note(Step.C, Duration.WHOLE)),
                time = TimeSignature(4, 4).takeIf {
                    i == 0
                },
            )
                .copy(directions = listOfNotNull(t))
        }
        val score = Score(ScoreMetadata(), listOf(part("Flute", null, *measures.toTypedArray())))
        val timeline = Timelines.of(score)
        val sequence = read(MidiFiles.write(score))
        return Triple(sequence, sequence.microsecondLength, (timeline.millisAt(timeline.length) * 1000).toLong())
    }

    @Test
    fun `tempos too slow for a MIDI tempo are written with a shorter quarter, and last as long as the timeline`() {
        // MIDI holds up to 16,777,215 microseconds a quarter: quarter = 3.6 or so. Quarter = 1 is 60,000,000.
        for ((perMinute, scale) in listOf(1 to 4, 2 to 2, 3 to 2, 4 to 1, 120 to 1)) {
            val (sequence, file, timeline) = lengths(tempo(Duration.QUARTER, perMinute))
            assertEquals(q / scale, sequence.resolution, "quarter = $perMinute")
            // Two whole notes at quarter = 1 are 8 minutes; the file and the timeline agree to a millisecond.
            assertTrue(abs(timeline - file) <= 1000, "quarter = $perMinute: $file against $timeline")
            // Bars stay where they are: 4/4 counts as many of the file's shorter quarters.
            val (beats, power) = sequence.metas(0, 0x58).single().second.take(2).map { it.toInt() }
            assertEquals(4.0 * scale, beats * 4.0 / (1 shl power), "quarter = $perMinute")
        }
        // The slowest a mark can be, a 32nd note at 1 a minute, and a change to a usual speed after it.
        val (sequence, file, timeline) = lengths(
            tempo(Duration(NoteValue.THIRTY_SECOND), 1),
            tempo(Duration.QUARTER, 90),
        )
        assertEquals(q / 32, sequence.resolution)
        assertTrue(abs(timeline - file) <= 1000, "$file against $timeline")
        assertEquals(2, sequence.metas(0, 0x51).size)
        // Far too fast, as an imported mark could be, goes at a quarter a millisecond, in the file and the timeline.
        val (fast, fastFile, fastTimeline) = lengths(tempo(Duration.WHOLE, Int.MAX_VALUE))
        val micros = fast.metas(0, 0x51).single().second.fold(0) { a, b -> (a shl 8) or (b.toInt() and 0xFF) }
        assertEquals(1000, micros)
        assertTrue(abs(fastTimeline - fastFile) <= 1000, "$fastFile against $fastTimeline")
    }

    @Test
    fun `notes above MIDI's highest, G 9, are played an octave lower`() {
        fun at(step: Step, alter: Int = 0) = NoteEvent(id(), listOf(Note(Pitch(step, 9, alter))), Duration.QUARTER)
        // G 9 is MIDI's highest, 127; G sharp 9 would be 128, and B double sharp 9, the model's highest, 133.
        val notes = listOf(at(Step.G), at(Step.G, 1), at(Step.B, 2), at(Step.C))
        val m = Measure.singleStaff(id(), notes)
        val shorts = read(MidiFiles.write(Score(ScoreMetadata(), listOf(part("Piccolo", null, m))))).shorts(1)
        val ons = shorts.filter { it.second.command == ShortMessage.NOTE_ON }.map { it.second.data1 }
        val offs = shorts.filter { it.second.command == ShortMessage.NOTE_OFF }.map { it.second.data1 }
        assertEquals(listOf(127, 116, 121, 120), ons)
        assertEquals(ons, offs)
        assertEquals(listOf(0, 11, 127), listOf(-12, 11, 127).map(MidiFiles::keyOf))
    }

    @Test
    fun `a note under a slur sounds its whole length, into the next`() {
        val d = note(Step.D)
        val c = note(Step.C).copy(slurTo = d.id)
        val m = Measure.singleStaff(id(), listOf(c, d, note(Step.E, Duration.HALF)))
        val shorts = read(MidiFiles.write(Score(ScoreMetadata(), listOf(part("Oboe", null, m))))).shorts(1)
        val offs = shorts.filter { it.second.command == ShortMessage.NOTE_OFF }.map { it.first }
        assertEquals(listOf(q.toLong(), ends(q, q), ends(2 * q, 2 * q)), offs)
    }

    @Test
    fun `a staccato note sounds half its length, a staccatissimo a quarter, a tenuto all of it`() {
        fun marked(step: Step, mark: Articulation) = note(step).copy(articulations = setOf(mark))
        val events = listOf(
            marked(Step.C, Articulation.STACCATO),
            marked(Step.D, Articulation.STACCATISSIMO),
            marked(Step.E, Articulation.TENUTO),
            note(Step.F),
        )
        val m = Measure.singleStaff(id(), events)
        val shorts = read(MidiFiles.write(Score(ScoreMetadata(), listOf(part("Oboe", null, m))))).shorts(1)
        val offs = shorts.filter { it.second.command == ShortMessage.NOTE_OFF }.map { it.first }
        assertEquals(listOf(q / 2L, q + q / 4L, 3L * q, ends(3 * q, q)), offs)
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
