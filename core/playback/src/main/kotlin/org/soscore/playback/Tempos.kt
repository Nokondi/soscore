package org.soscore.playback

import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.Score

/**
 * How fast a score goes: its tempo marks, in any part, in the order they're played. A metronome mark sets the speed
 * (a dotted quarter = 60 is 90 quarter notes a minute); a tempo in words alone ("Allegro") is looked up in [WORDS];
 * other words ("a tempo", "rit.") change nothing. Quarter = [DEFAULT] until the first mark that sets a speed.
 */
internal object Tempos {
    const val DEFAULT = 120.0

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

    fun of(score: Score, played: List<PlayedMeasure>): List<TempoChange> {
        val marks = played.flatMap { measure ->
            score.parts.flatMap { part ->
                part.measures.getOrNull(measure.index)?.directions.orEmpty().mapNotNull { d ->
                    (d.content as? DirectionContent.Tempo)?.let(::speedOf)?.let { measure.start + d.offset to it }
                }
            }
        }
        val changes = mutableListOf(TempoChange(0, DEFAULT))
        // Two marks at once, as in two parts: the first part's. (The sort keeps parts in order.)
        for ((at, speed) in marks.sortedBy { it.first }.distinctBy { it.first }) {
            when {
                at == 0 -> changes[0] = TempoChange(0, speed)
                changes.last().quarterPerMinute != speed -> changes += TempoChange(at, speed)
            }
        }
        return changes
    }

    /** The speed [tempo] sets, in quarter notes a minute, or null if it sets none. */
    fun speedOf(tempo: DirectionContent.Tempo): Double? {
        val beat = tempo.beat
        val perMinute = tempo.perMinute
        if (beat != null && perMinute != null) return perMinute * beat.ticks.toDouble() / Duration.QUARTER.ticks
        val words = tempo.text.lowercase().split(Regex("[^\\p{L}]+"))
        return WORDS.firstOrNull { (word, _) -> words.any { it.startsWith(word) } }?.second
    }
}
