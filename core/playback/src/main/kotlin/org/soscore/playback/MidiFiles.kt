package org.soscore.playback

import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import org.soscore.model.Measure
import org.soscore.model.Score
import org.soscore.model.TimeSignature
import org.soscore.playback.MidiBytes.fixed
import org.soscore.playback.MidiBytes.meta
import org.soscore.playback.MidiBytes.variable

/**
 * Writes a score as a Standard MIDI File (type 1), for Android's own synthesizer to play, or to save: [Timeline]'s
 * ticks, a quarter note's worth being [Timeline.TICKS_PER_QUARTER].
 *
 * - **The first track:** the title, the tempo changes, and each time signature where it's played.
 * - **A track for each part:** its name, its instrument ([GeneralMidi]) on its own channel, and its notes, each a
 *   little short of its full length (at most a 32nd note), so repeated notes are heard apart, or as long as its
 *   [Touch] says (staccato, half its length). Channel 10 is left out:
 *   General MIDI keeps it for drums. Past 15 parts, channels are shared.
 * - **Length:** to the end of the last measure, rests and all.
 * - **The highest notes:** MIDI's keys go up to G 9 (127), the model's pitches to B double sharp 9 (133). Notes
 *   above G 9 are played an octave lower ([keyOf]), the same note an octave down, rather than written as bytes MIDI
 *   would misread.
 * - **Very slow tempos:** a MIDI tempo is at most 16,777,215 microseconds a quarter note (three bytes), quarter = 3.6
 *   or so. Slower, the file counts fewer ticks to its quarter note ([timebase]) and gives each tempo as that much
 *   shorter a quarter, so every tick still lasts what the timeline says; the time signatures are restated to match,
 *   so bars stay where they are.
 */
object MidiFiles {
    fun write(score: Score, timeline: Timeline = Timelines.of(score)): ByteArray {
        val scale = timebase(timeline.tempos.minOfOrNull { it.quarterPerMinute } ?: Tempos.DEFAULT)
        val tracks = listOf(conductor(score, timeline, scale)) +
            score.parts.indices.map { p -> part(score, p, timeline) }
        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray())
        out.write(fixed(HEADER_LENGTH, LENGTH_BYTES))
        out.write(fixed(TYPE_TRACKS_TOGETHER, SHORT_BYTES))
        out.write(fixed(tracks.size, SHORT_BYTES))
        out.write(fixed(Timeline.TICKS_PER_QUARTER / scale, SHORT_BYTES))
        for (track in tracks) {
            out.write("MTrk".toByteArray())
            out.write(fixed(track.size, LENGTH_BYTES))
            out.write(track)
        }
        return out.toByteArray()
    }

    /** The channel part [p] plays on: one each, leaving out channel 10 (9 from 0), shared past 15 parts. */
    fun channelFor(p: Int): Int = CHANNELS[p % CHANNELS.size]

    private val CHANNELS = (0 until CHANNEL_COUNT).filter { it != DRUMS }

    /**
     * How many of the timeline's ticks make the file's quarter note shorter by, for the tempo [slowest] (in quarter
     * notes a minute) to fit in a MIDI tempo: 1 but for very slow tempos, and at most [MOST_SCALE], which fits
     * [Tempos.SLOWEST]. A power of two, so the file's ticks to a quarter stay whole and its time signatures can say it.
     */
    internal fun timebase(slowest: Double): Int {
        var scale = 1
        while (MICROS_PER_MINUTE / (slowest * scale) > MAX_TEMPO && scale < MOST_SCALE) scale *= 2
        return scale
    }

    /** The title, the tempo changes and the time signatures, the file's quarter note [scale] times shorter. */
    private fun conductor(score: Score, timeline: Timeline, scale: Int): ByteArray {
        val events = mutableListOf<TimedEvent>()
        val title = score.metadata.title
        if (title.isNotBlank()) events += TimedEvent(0, 0, meta(TRACK_NAME, title.toByteArray()))
        for (tempo in timeline.tempos) {
            val micros = (MICROS_PER_MINUTE / (tempo.quarterPerMinute * scale)).roundToInt().coerceIn(1, MAX_TEMPO)
            events += TimedEvent(tempo.at, 1, meta(TEMPO, fixed(micros, TEMPO_BYTES)))
        }
        var time: TimeSignature? = null
        val measures = score.parts.firstOrNull()?.measures.orEmpty()
        for (played in timeline.measures) {
            // Each change, and the one in force wherever a repeat goes back to.
            val current = timeSignatureAt(measures, played.index)
            if (current != null && current != time) {
                time = current
                val signature = signatureOf(current, scale)
                events += TimedEvent(played.start, 1, meta(TIME_SIGNATURE, signature))
            }
        }
        return track(events, timeline.length)
    }

    /**
     * [time] as a MIDI time signature, in a file whose quarter note is [scale] times shorter: each beat that many
     * times longer, or, past a whole note, that many more beats. 4/4 at a scale of 4 is 4/1; at 8, 8/1.
     */
    private fun signatureOf(time: TimeSignature, scale: Int): ByteArray {
        val power = Integer.numberOfTrailingZeros(time.beatType) - Integer.numberOfTrailingZeros(scale)
        val beats = (time.beats shl maxOf(0, -power)).coerceAtMost(MAX_BYTE)
        return byteArrayOf(beats.toByte(), maxOf(0, power).toByte(), CLOCKS_PER_CLICK, THIRTY_SECONDS)
    }

    /** The time signature in force in measure [index] of [measures]. */
    private fun timeSignatureAt(measures: List<Measure>, index: Int) =
        (index downTo 0).firstNotNullOfOrNull { measures.getOrNull(it)?.time }

    /** Part [p]'s name, instrument and notes. */
    private fun part(score: Score, p: Int, timeline: Timeline): ByteArray {
        val part = score.parts[p]
        val channel = channelFor(p)
        val events = mutableListOf<TimedEvent>()
        if (part.name.isNotBlank()) events += TimedEvent(0, 0, meta(TRACK_NAME, part.name.toByteArray()))
        events += TimedEvent(0, 1, byteArrayOf((PROGRAM or channel).toByte(), GeneralMidi.programFor(part).toByte()))
        for (note in timeline.notes) {
            if (note.part != p) continue
            val sounding = sounding(note)
            val velocity = note.velocity.coerceIn(1, MAX_DATA)
            // Notes ending sort before notes starting at the same moment, so a repeated note sounds again.
            val key = keyOf(note.pitch).toByte()
            val on = byteArrayOf((NOTE_ON or channel).toByte(), key, velocity.toByte())
            val off = byteArrayOf((NOTE_OFF or channel).toByte(), key, 0)
            events += TimedEvent(note.start, STARTS, on)
            events += TimedEvent(note.start + sounding, ENDS, off)
        }
        return track(events, timeline.length)
    }

    /**
     * How long [note] sounds, in ticks: a little short, so the next is heard apart from it; under a slur or tenuto, its
     * whole length; staccato, half; staccatissimo, a quarter.
     */
    internal fun sounding(note: TimedNote): Int = when (note.touch) {
        Touch.NORMAL -> note.length - minOf(note.length / SHORTER_BY, MOST_SHORTER)
        Touch.HELD -> note.length
        Touch.STACCATO -> maxOf(1, note.length / 2)
        Touch.STACCATISSIMO -> maxOf(1, note.length / QUARTER_OF)
    }

    /** The MIDI key [pitch] (middle C 60) is played on: itself, or, outside MIDI's 0 to 127, by octaves into it. */
    internal fun keyOf(pitch: Int): Int {
        var key = pitch
        while (key > MAX_DATA) key -= OCTAVE
        while (key < 0) key += OCTAVE
        return key
    }

    /** One event at [tick]: [order] says which of those at one moment come first. */
    private class TimedEvent(val tick: Int, val order: Int, val bytes: ByteArray)

    /** [events] as a track's bytes, in time, ending at [end]. */
    private fun track(events: List<TimedEvent>, end: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var last = 0
        for (event in events.sortedWith(compareBy({ it.tick }, { it.order }))) {
            out.write(variable(event.tick - last))
            out.write(event.bytes)
            last = event.tick
        }
        out.write(variable(maxOf(0, end - last)))
        out.write(meta(END_OF_TRACK, ByteArray(0)))
        return out.toByteArray()
    }

    /** At one moment: names, then settings, then notes ending, then notes starting. */
    private const val ENDS = 2
    private const val STARTS = 3
    private const val HEADER_LENGTH = 6

    /** How many bytes lengths, the header's numbers, and a tempo take. */
    private const val LENGTH_BYTES = 4
    private const val SHORT_BYTES = 2
    private const val TEMPO_BYTES = 3
    private const val TYPE_TRACKS_TOGETHER = 1
    private const val CHANNEL_COUNT = 16
    private const val DRUMS = 9
    private const val NOTE_OFF = 0x80
    private const val NOTE_ON = 0x90
    private const val PROGRAM = 0xC0
    private const val TRACK_NAME = 0x03
    private const val TEMPO = 0x51
    private const val TIME_SIGNATURE = 0x58
    private const val END_OF_TRACK = 0x2F
    private const val MAX_DATA = 127
    private const val OCTAVE = 12
    private const val MICROS_PER_MINUTE = 60_000_000.0

    /** The longest MIDI tempo, in microseconds a quarter note: three bytes' worth. */
    private const val MAX_TEMPO = 0xFFFFFF

    /** The most [timebase] shortens the file's quarter by: 960 ticks to the timeline's quarter, 15 to the file's. */
    private const val MOST_SCALE = 64
    private const val MAX_BYTE = 0xFF
    private const val CLOCKS_PER_CLICK: Byte = 24
    private const val THIRTY_SECONDS: Byte = 8
    private const val SHORTER_BY = 10
    private const val QUARTER_OF = 4
    private const val MOST_SHORTER = Timeline.TICKS_PER_QUARTER / 8
}
