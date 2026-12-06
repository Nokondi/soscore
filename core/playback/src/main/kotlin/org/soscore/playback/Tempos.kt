package org.soscore.playback

import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.Score

/**
 * How fast a score goes: its tempo marks, in any part, in the order they're played. A metronome mark sets the speed
 * (a dotted quarter = 60 is 90 quarter notes a minute); a tempo in words alone ("Allegro") is looked up in [WORDS];
 * other words ("a tempo", "rit.") change nothing. Quarter = [DEFAULT] until the first mark that sets a speed.
 * Speeds are kept between [SLOWEST] and [FASTEST], so that every speed can be written to a MIDI file ([MidiFiles]) and
 * played as the timeline times it.
 */
internal object Tempos {
    const val DEFAULT = 120.0

    /** A quarter note every 16 minutes: slower than any mark can be (a 32nd note at 1 a minute is one every 8). */
    const val SLOWEST = 1.0 / 16

    /** A quarter note a millisecond. */
    const val FASTEST = 60_000.0

    /**
     * Speeds for tempo words, in quarter notes a minute, looked for at the start of a word: those that start
     * another (allegretto, allegro) come first.
     */
    val WORDS = listOf(
        "prestissimo" to 200.0,
        "presto" to 176.0,
        "vivace" to 156.0,
        "allegretto" to 116.0,
        "allegro" to 132.0,
        "moderato" to 112.0,
        "andantino" to 96.0,
        "andante" to 92.0,
        "adagietto" to 76.0,
        "adagio" to 70.0,
        "larghetto" to 60.0,
        "lento" to 52.0,
        "largo" to 50.0,
        "grave" to 40.0,
    )

    /**
     * The tempo changes as [played]: each mark where it's played, and, where a repeat goes back, the speed in force
     * there in the score, so the second time through starts as the first did (quarter = 80 before a repeat and 132
     * near its end: the repeat starts again at 80).
     */
    fun of(score: Score, played: List<PlayedMeasure>): List<TempoChange> {
        // (when, priority, speed): a mark at a moment wins over a speed restored there by going back.
        val events = mutableListOf<Triple<Int, Int, Double>>()
        for ((i, measure) in played.withIndex()) {
            for ((offset, speed) in marksIn(score, measure.index)) events += Triple(measure.start + offset, 0, speed)
            if (i > 0 && measure.index <= played[i - 1].index) {
                events += Triple(measure.start, 1, speedBefore(score, measure.index))
            }
        }
        val changes = mutableListOf(TempoChange(0, DEFAULT))
        for ((at, _, speed) in events.sortedWith(compareBy({ it.first }, { it.second })).distinctBy { it.first }) {
            when {
                at == 0 -> changes[0] = TempoChange(0, speed)
                changes.last().quarterPerMinute != speed -> changes += TempoChange(at, speed)
            }
        }
        return changes
    }

    /**
     * [changes] with the music going [FERMATA_SLOWER] times slower over each of [held], the ticks a fermata sounds,
     * so it lasts that much longer, then back to the speed it was.
     */
    fun held(changes: List<TempoChange>, held: List<IntRange>): List<TempoChange> {
        if (held.isEmpty()) return changes
        val points = (changes.map { it.at } + held.flatMap { listOf(it.first, it.last + 1) }).toSortedSet()
        val out = mutableListOf<TempoChange>()
        for (at in points) {
            val speed = changes.last { it.at <= at }.quarterPerMinute
            val now = if (held.any { at in it }) maxOf(SLOWEST, speed / FERMATA_SLOWER) else speed
            if (out.lastOrNull()?.quarterPerMinute != now) out += TempoChange(at, now)
        }
        return out
    }

    /** How many times slower the music goes while a fermata is held. */
    const val FERMATA_SLOWER = 2.0

    /**
     * The speeds marked in measure [index], each with its offset into the measure, in order. Two marks at once, as
     * in two parts: the first part's.
     */
    private fun marksIn(score: Score, index: Int): List<Pair<Int, Double>> = score.parts.flatMap { part ->
        part.measures.getOrNull(index)?.directions.orEmpty().mapNotNull { d ->
            (d.content as? DirectionContent.Tempo)?.let(::speedOf)?.let { d.offset to it }
        }
    }.sortedBy { it.first }.distinctBy { it.first }

    /** The speed in force at the start of measure [index], reading the score in order: the latest mark before it. */
    private fun speedBefore(score: Score, index: Int): Double =
        (index - 1 downTo 0).firstNotNullOfOrNull { marksIn(score, it).lastOrNull()?.second } ?: DEFAULT

    /** The speed [tempo] sets, in quarter notes a minute, or null if it sets none. */
    fun speedOf(tempo: DirectionContent.Tempo): Double? {
        val beat = tempo.beat
        val perMinute = tempo.perMinute
        if (beat != null && perMinute != null) {
            return (perMinute * beat.ticks.toDouble() / Duration.QUARTER.ticks).coerceIn(SLOWEST, FASTEST)
        }
        val words = tempo.text.lowercase().split(Regex("[^\\p{L}]+"))
        return WORDS.firstOrNull { (word, _) -> words.any { it.startsWith(word) } }?.second
    }
}
