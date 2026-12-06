package org.soscore.playback

import org.soscore.model.Duration

/**
 * A note to sound: MIDI [pitch] (middle C is 60), from [start] for [length] ticks of the played score, as hard as
 * [velocity] (1 to 127), in [part] on its [staff]. Tied notes are one note. How much of its length it sounds is its
 * [touch].
 */
data class TimedNote(
    val part: Int,
    val staff: Int,
    val pitch: Int,
    val start: Int,
    val length: Int,
    val velocity: Int,
    val touch: Touch = Touch.NORMAL,
)

/** How much of its length a note sounds. */
enum class Touch {
    /** A little short of it, so the next note is heard apart. */
    NORMAL,

    /** All of it, running into the next note: under a slur, or tenuto. */
    HELD,

    /** Half of it. */
    STACCATO,

    /** A quarter of it. */
    STACCATISSIMO,
}

/** From [at] ticks of the played score, the music goes at [quarterPerMinute] quarter notes a minute. */
data class TempoChange(val at: Int, val quarterPerMinute: Double)

/**
 * Measure [index] of the score as played, from [start] ticks for [length]: a repeated measure is played, and listed,
 * twice.
 */
data class PlayedMeasure(val index: Int, val start: Int, val length: Int) {
    val end: Int get() = start + length
}

/**
 * A score as it's played: its [notes], when the tempo changes, and its measures in the order they're played, repeats
 * taken. Times are ticks of the played score, [TICKS_PER_QUARTER] to a quarter note, which [millisAt] and [tickAt]
 * turn into time and back. Made by [Timelines.of].
 */
class Timeline(val notes: List<TimedNote>, val tempos: List<TempoChange>, val measures: List<PlayedMeasure>) {
    init {
        require(tempos.isNotEmpty() && tempos.first().at == 0) { "the tempo must be set from the start" }
        require(tempos.zipWithNext().all { (a, b) -> a.at < b.at }) { "tempo changes must be in order" }
    }

    /** How long the score plays, in ticks: to the end of its last measure. */
    val length: Int get() = measures.lastOrNull()?.end ?: 0

    /** How long it plays, in milliseconds. */
    val millis: Long get() = millisAt(length)

    /** The time [tick] ticks into the played score is reached, in milliseconds from its start. */
    fun millisAt(tick: Int): Long {
        var millis = 0.0
        for ((i, tempo) in tempos.withIndex()) {
            if (tick <= tempo.at) break
            val until = minOf(tick, tempos.getOrNull(i + 1)?.at ?: tick)
            millis += (until - tempo.at) * millisPerTick(tempo)
        }
        return Math.round(millis)
    }

    /** The tick of the played score reached [millis] milliseconds from its start. */
    fun tickAt(millis: Long): Int {
        var left = millis.toDouble()
        for ((i, tempo) in tempos.withIndex()) {
            val next = tempos.getOrNull(i + 1)?.at
            val span = next?.let { (it - tempo.at) * millisPerTick(tempo) }
            // A hair over, so that a time a measure starts at isn't counted a tick short of it.
            if (span == null || left < span) return tempo.at + (left / millisPerTick(tempo) + ROUNDING).toInt()
            left -= span
        }
        return length
    }

    /** The measure being played at [tick], or null before the start or after the end. */
    fun measureAt(tick: Int): PlayedMeasure? = measures.firstOrNull { tick >= it.start && tick < it.end }

    /** Where measure [index] of the score is first played, at or after [from] ticks; null if it isn't then. */
    fun firstPlayed(index: Int, from: Int = 0): PlayedMeasure? =
        measures.firstOrNull { it.index == index && it.start >= from }

    /**
     * This timeline played only until [tick]: what's later left out, a note or measure that goes on past it cut
     * short there. For playing a range of measures, which then ends by itself.
     */
    fun until(tick: Int): Timeline = Timeline(
        notes.filter { it.start < tick }.map { it.copy(length = minOf(it.length, tick - it.start)) },
        tempos.filter { it.at == 0 || it.at < tick },
        measures.filter { it.start < tick }.map { it.copy(length = minOf(it.length, tick - it.start)) },
    )

    companion object {
        const val TICKS_PER_QUARTER = Duration.TICKS_PER_QUARTER

        private const val MILLIS_PER_MINUTE = 60_000.0
        private const val ROUNDING = 1e-6

        private fun millisPerTick(tempo: TempoChange) = MILLIS_PER_MINUTE / tempo.quarterPerMinute / TICKS_PER_QUARTER
    }
}
