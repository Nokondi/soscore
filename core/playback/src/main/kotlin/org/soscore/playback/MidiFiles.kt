package org.soscore.playback

import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import org.soscore.model.Measure
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/**
 * Writes a score as a Standard MIDI File (type 1), for Android's own synthesizer to play, or to save: [Timeline]'s
 * ticks, a quarter note's worth being [Timeline.TICKS_PER_QUARTER].
 *
 * - **The first track:** the title, the tempo changes, and each time signature where it's played.
 * - **A track for each part:** its name, its instrument ([GeneralMidi]) on its own channel, and its notes, each a
 *   little short of its full length (at most a 32nd note), so repeated notes are heard apart. Channel 10 is left out:
 *   General MIDI keeps it for drums. Past 15 parts, channels are shared.
 * - **Length:** to the end of the last measure, rests and all.
 */
object MidiFiles {
    fun write(score: Score, timeline: Timeline = Timelines.of(score)): ByteArray {
        val tracks = listOf(conductor(score, timeline)) +
            score.parts.indices.map { p -> part(score, p, timeline) }
        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray())
        out.write(fixed(HEADER_LENGTH, LENGTH_BYTES))
        out.write(fixed(TYPE_TRACKS_TOGETHER, SHORT_BYTES))
        out.write(fixed(tracks.size, SHORT_BYTES))
        out.write(fixed(Timeline.TICKS_PER_QUARTER, SHORT_BYTES))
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

    /** The title, the tempo changes and the time signatures. */
    private fun conductor(score: Score, timeline: Timeline): ByteArray {
        val events = mutableListOf<TimedEvent>()
        val title = score.metadata.title
        if (title.isNotBlank()) events += TimedEvent(0, 0, meta(TRACK_NAME, title.toByteArray()))
        for (tempo in timeline.tempos) {
            val micros = (MICROS_PER_MINUTE / tempo.quarterPerMinute).roundToInt()
            events += TimedEvent(tempo.at, 1, meta(TEMPO, fixed(micros, TEMPO_BYTES)))
        }
        var time: TimeSignature? = null
        val measures = score.parts.firstOrNull()?.measures.orEmpty()
        for (played in timeline.measures) {
            // Each change, and the one in force wherever a repeat goes back to.
            val current = timeSignatureAt(measures, played.index)
            if (current != null && current != time) {
                time = current
                val power = Integer.numberOfTrailingZeros(current.beatType)
                val signature = byteArrayOf(current.beats.toByte(), power.toByte(), CLOCKS_PER_CLICK, THIRTY_SECONDS)
                events += TimedEvent(played.start, 1, meta(TIME_SIGNATURE, signature))
            }
        }
        return track(events, timeline.length)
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
            val sounding = note.length - minOf(note.length / SHORTER_BY, MOST_SHORTER)
            val velocity = note.velocity.coerceIn(1, MAX_DATA)
            // Notes ending sort before notes starting at the same moment, so a repeated note sounds again.
            val on = byteArrayOf((NOTE_ON or channel).toByte(), note.pitch.toByte(), velocity.toByte())
            val off = byteArrayOf((NOTE_OFF or channel).toByte(), note.pitch.toByte(), 0)
            events += TimedEvent(note.start, STARTS, on)
            events += TimedEvent(note.start + sounding, ENDS, off)
        }
        return track(events, timeline.length)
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

    private fun meta(type: Int, data: ByteArray): ByteArray =
        byteArrayOf(META.toByte(), type.toByte()) + variable(data.size) + data

    /** [value] in [bytes] bytes, most significant first. */
    private fun fixed(value: Int, bytes: Int) = ByteArray(bytes) { i -> (value shr (BITS * (bytes - 1 - i))).toByte() }

    /** A MIDI variable-length quantity: seven bits a byte, the high bit set on all but the last. */
    private fun variable(value: Int): ByteArray {
        var v = value
        val groups = mutableListOf(v and SEVEN_BITS)
        v = v ushr SEVEN
        while (v > 0) {
            groups.add(0, (v and SEVEN_BITS) or HIGH_BIT)
            v = v ushr SEVEN
        }
        return ByteArray(groups.size) { groups[it].toByte() }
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
    private const val META = 0xFF
    private const val TRACK_NAME = 0x03
    private const val TEMPO = 0x51
    private const val TIME_SIGNATURE = 0x58
    private const val END_OF_TRACK = 0x2F
    private const val MAX_DATA = 127
    private const val MICROS_PER_MINUTE = 60_000_000.0
    private const val CLOCKS_PER_CLICK: Byte = 24
    private const val THIRTY_SECONDS: Byte = 8
    private const val SHORTER_BY = 10
    private const val MOST_SHORTER = Timeline.TICKS_PER_QUARTER / 8
    private const val BITS = 8
    private const val SEVEN = 7
    private const val SEVEN_BITS = 0x7F
    private const val HIGH_BIT = 0x80
}
