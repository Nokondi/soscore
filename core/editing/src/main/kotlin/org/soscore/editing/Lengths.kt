package org.soscore.editing

import org.soscore.model.Beaming
import org.soscore.model.Duration
import org.soscore.model.NoteValue
import org.soscore.model.TimeSignature

/** Writing a length of time, in ticks, as notes or rests. */
internal object Lengths {
    /** Every duration soscore has, longest first. */
    private val ALL: List<Duration> = NoteValue.entries
        .flatMap { value -> (0..2).mapNotNull { dots -> runCatching { Duration(value, dots) }.getOrNull() } }
        .sortedByDescending { it.ticks }

    private val PLAIN: List<Duration> = NoteValue.entries.map { Duration(it) }

    /** The one duration [ticks] long, or null if there's none. */
    fun single(ticks: Int): Duration? = ALL.firstOrNull { it.ticks == ticks }

    /**
     * [ticks] as notes tied together, longest first: a half and an eighth for five eighths. Each note is the longest
     * that leaves a length the rest can still be written in, so a choice that would leave less than the shortest note
     * gives way to a shorter one: five thirty-seconds are a dotted thirty-second and a thirty-second, not a sixteenth
     * and a sixty-fourth soscore doesn't have. Null if it can't be written with soscore's note values, which only
     * lengths left over from imported double dots can't.
     */
    fun tied(ticks: Int): List<Duration>? = tied(ticks, HashMap())

    /** [tied], remembering in [known] how each length left over is written, or that it can't be. */
    private fun tied(ticks: Int, known: HashMap<Int, List<Duration>?>): List<Duration>? {
        if (ticks == 0) return emptyList()
        if (ticks in known) return known[ticks]
        val written = ALL.asSequence()
            .filter { it.ticks <= ticks }
            .firstNotNullOfOrNull { d -> tied(ticks - d.ticks, known)?.let { listOf(d) + it } }
        known[ticks] = written
        return written
    }

    /**
     * Rests for the time from [start] to [end] of a measure in [time], counted from where a full measure starts
     * (so a pickup's beats line up with the measures after it). The rests show the beat groups, as `Beaming` sees
     * them: within a group, rests fill to the next division of the beat, then the group; a rest covers several
     * groups only from a point it divides evenly, so a half rest in 4/4 starts on beat 1 or 3, never 2. Dotted rests
     * cover whole beats in compound time only, and a rest covers several groups only if they're all the same length,
     * so 7/8's two, two and three eighths each get their own.
     *
     * Where those rules would leave time no rest can fill, as an imported note of an odd length can, the rest there
     * gives way to the longest rest, dotted or not, that leaves time the rest can still be written in. Null only if
     * the time can't be written with soscore's rests at all.
     */
    fun rests(start: Int, end: Int, time: TimeSignature): List<Duration>? = rests(start, end, time, HashMap())

    /** [rests] from [t], remembering in [known] how the time from each point is written, or that it can't be. */
    private fun rests(t: Int, end: Int, time: TimeSignature, known: HashMap<Int, List<Duration>?>): List<Duration>? {
        if (t == end) return emptyList()
        if (t in known) return known[t]
        val ruled = ruled(t, end, time)
        val written = (listOfNotNull(ruled) + ALL.filter { it.ticks <= end - t && it != ruled })
            .asSequence()
            .firstNotNullOfOrNull { d -> rests(t + d.ticks, end, time, known)?.let { listOf(d) + it } }
        known[t] = written
        return written
    }

    /** The rest the rules give from [t], with [end] the end of the rests, or null if they give none. */
    private fun ruled(t: Int, end: Int, time: TimeSignature): Duration? {
        val group = Beaming.beatGroup(time, t)
        val groupEnd = group.last + 1
        return if (t == group.first && end >= groupEnd) {
            wholeGroups(t, end, time, groupEnd - group.first)
        } else {
            withinGroup(t, minOf(end, groupEnd), group.first)
        }
    }

    /** Whether every beat group of a measure in [time] is the same length, as in 4/4 and 6/8 but not 7/8. */
    private fun evenGroups(time: TimeSignature): Boolean {
        val first = Beaming.beatGroup(time, 0)
        return Beaming.beatGroup(time, time.measureTicks - 1).let { it.last - it.first == first.last - first.first }
    }

    /** The longest plain rest from [t] to no further than [limit], dividing the beat group from [groupStart]. */
    private fun withinGroup(t: Int, limit: Int, groupStart: Int): Duration? =
        PLAIN.firstOrNull { it.ticks <= limit - t && (t - groupStart) % it.ticks == 0 }

    /** The longest rest from [t], the start of a beat group [groupLength] long, covering whole groups. */
    private fun wholeGroups(t: Int, end: Int, time: TimeSignature, groupLength: Int): Duration? {
        val dotted = single(groupLength)?.dots == 1
        val most = if (evenGroups(time)) end - t else groupLength
        return ALL.firstOrNull { d ->
            d.ticks <= minOf(end - t, most) &&
                (d.dots == 0 || (dotted && d.dots == 1)) &&
                t % d.ticks == 0 &&
                Beaming.beatGroup(time, t + d.ticks).first == t + d.ticks
        } ?: single(groupLength) ?: withinGroup(t, t + groupLength, t)
    }
}
