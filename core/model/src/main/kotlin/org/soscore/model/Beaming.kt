package org.soscore.model

/** How one beam of a note joins its neighbours, as MusicXML names them. */
enum class BeamType { BEGIN, CONTINUE, END, FORWARD_HOOK, BACKWARD_HOOK }

/**
 * Automatic beaming: which notes on one staff of a measure are beamed together, and how.
 *
 * Notes of an eighth or shorter are beamed within each beat group of the time signature; rests and longer notes
 * break the beam, and a beam never crosses a beat group. Beat groups are the beat in simple time (a quarter, or a
 * half in 2/2), a dotted quarter in compound time (6/8, 9/8, 12/8), and 3+2 or 2+...+3 eighths in 5/8 and 7/8. In
 * 4/4, four plain eighths filling half the measure are beamed as one group, as most engravers do.
 *
 * The layout draws these beams and the MusicXML writer writes them, so both agree.
 */
object Beaming {

    /**
     * The beamed groups among [events], one staff of a measure in [time], as lists of indices into [events]. Each
     * group has at least two notes. A [pickup] measure's events end where a full measure would, so its beats line
     * up with the measures after it.
     */
    fun groups(events: List<Event>, time: TimeSignature, pickup: Boolean = false): List<List<Int>> {
        val total = events.sumOf { it.duration.ticks }
        val beats = beatGroups(time)
        // A tuplet's notes are beamed as a group of their own, wherever it falls in the beat.
        val tupletOf = IntArray(events.size) { -1 }
        Tuplets.groups(events).forEachIndexed { k, range -> range.forEach { tupletOf[it] = k } }
        var t = if (pickup) (time.measureTicks - total).coerceAtLeast(0) else 0
        val groups = mutableListOf<List<Int>>()
        var run = mutableListOf<Int>()
        var runGroup = -1
        fun close() {
            if (run.size >= 2) groups += run
            run = mutableListOf()
        }
        events.forEachIndexed { i, event ->
            val start = t
            t += event.duration.ticks
            val tuplet = tupletOf[i]
            val group = if (tuplet >= 0) -2 - tuplet else beats.of(start)
            val beamable = event is NoteEvent && event.duration.value.ticks <= NoteValue.EIGHTH.ticks &&
                (tuplet >= 0 || beats.of(t - 1) == group)
            if (!beamable || group != runGroup) close()
            if (beamable) {
                run += i
                runGroup = group
            } else {
                runGroup = -1
            }
        }
        close()
        return mergeHalves(groups, events, time, pickup)
    }

    /**
     * Each note's beams in [group] (the events of one beamed group, in order), from the main beam out: one for an
     * eighth, two for a sixteenth, three for a thirty-second. A beam a note shares with neither neighbour is a
     * hook, pointing into the group.
     */
    fun beams(group: List<Event>): List<List<BeamType>> {
        val levels = group.map { levels(it.duration.value) }
        return group.indices.map { i ->
            (1..levels[i]).map { level ->
                val before = i > 0 && levels[i - 1] >= level
                val after = i < group.lastIndex && levels[i + 1] >= level
                when {
                    before && after -> BeamType.CONTINUE
                    before -> BeamType.END
                    after -> BeamType.BEGIN
                    i == 0 -> BeamType.FORWARD_HOOK
                    else -> BeamType.BACKWARD_HOOK
                }
            }
        }
    }

    /**
     * The beat group of a measure in [time] that [tick] falls in, as the ticks it starts and ends at: the same groups
     * that beams keep within, and that rests are written to show.
     */
    fun beatGroup(time: TimeSignature, tick: Int): IntRange {
        val groups = beatGroups(time)
        val group = groups.of(tick)
        return groups.start(group) until groups.start(group + 1)
    }

    /** How many beams a note of [value] has: one for an eighth, and one more for each halving after it. */
    private fun levels(value: NoteValue): Int =
        generateSequence(NoteValue.EIGHTH.ticks) { it / 2 }.takeWhile { it >= value.ticks }.count()

    /**
     * The beat groups of a measure in [time]: [count] groups of [first] ticks, then groups of [rest] ticks, going on
     * past the end of the measure. Worked out from the tick, not listed, so a time signature with a huge number of
     * beats costs nothing.
     */
    private class BeatGroups(val first: Int, val count: Int, val rest: Int) {
        /** The beat group [tick] falls in. */
        fun of(tick: Int): Int {
            val head = first * count
            return if (tick < head) tick / first else count + (tick - head) / rest
        }

        /** The tick beat group [group] starts at. */
        fun start(group: Int): Int = if (group <= count) group * first else first * count + (group - count) * rest
    }

    private fun beatGroups(time: TimeSignature): BeatGroups {
        val eighth = NoteValue.EIGHTH.ticks
        val two = 2 * eighth
        val three = EIGHTHS_PER_BEAT_IN_COMPOUND * eighth
        return when {
            time.beatType == EIGHTHS && time.beats % EIGHTHS_PER_BEAT_IN_COMPOUND == 0 -> BeatGroups(three, 0, three)

            // 5/8 is 3+2; other odd eighths are twos ending with a three, as 7/8 is 2+2+3.
            time.beatType == EIGHTHS && time.beats == FIVE -> BeatGroups(three, 1, two)

            time.beatType == EIGHTHS && time.beats % 2 == 1 ->
                BeatGroups(two, (time.beats / 2 - 1).coerceAtLeast(0), three)

            time.beatType == EIGHTHS -> BeatGroups(two, 0, two)

            time.beatType > EIGHTHS -> BeatGroups(NoteValue.QUARTER.ticks, 0, NoteValue.QUARTER.ticks)

            else -> (NoteValue.WHOLE.ticks / time.beatType).let { BeatGroups(it, 0, it) }
        }
    }

    /** In 4/4, two beamed beats that are exactly four plain eighths filling half the measure become one group. */
    private fun mergeHalves(
        groups: List<List<Int>>,
        events: List<Event>,
        time: TimeSignature,
        pickup: Boolean,
    ): List<List<Int>> {
        if (pickup || (time != TimeSignature.FOUR_FOUR && time != COMMON)) return groups
        val result = mutableListOf<List<Int>>()
        var i = 0
        while (i < groups.size) {
            val a = groups[i]
            val b = groups.getOrNull(i + 1)
            val merged = b?.let { a + it }
            if (merged != null && isHalfOfEighths(merged, events)) {
                result += merged
                i += 2
            } else {
                result += a
                i++
            }
        }
        return result
    }

    /** Whether [group] is four plain eighths in a row, starting on beat 1 or beat 3 of a 4/4 measure. */
    private fun isHalfOfEighths(group: List<Int>, events: List<Event>): Boolean {
        val consecutive = group.zipWithNext().all { (x, y) -> y == x + 1 }
        val eighths = group.size == EIGHTHS_PER_HALF && group.all { events[it].duration == Duration.EIGHTH }
        val start = events.take(group.first()).sumOf { it.duration.ticks }
        return consecutive && eighths && start % NoteValue.HALF.ticks == 0
    }

    private const val EIGHTHS = 8
    private const val FIVE = 5

    /** Compound time (6/8, 9/8, 12/8) beats in dotted quarters: three eighths each. */
    private const val EIGHTHS_PER_BEAT_IN_COMPOUND = 3
    private const val EIGHTHS_PER_HALF = 4
    private val COMMON = TimeSignature(4, 4, TimeSymbol.COMMON)
}
