package org.soscore.model

/** Undotted note values, from whole note to 32nd note. */
enum class NoteValue(val ticks: Int) {
    WHOLE(Duration.TICKS_PER_QUARTER * 4),
    HALF(Duration.TICKS_PER_QUARTER * 2),
    QUARTER(Duration.TICKS_PER_QUARTER),
    EIGHTH(Duration.TICKS_PER_QUARTER / 2),
    SIXTEENTH(Duration.TICKS_PER_QUARTER / 4),
    THIRTY_SECOND(Duration.TICKS_PER_QUARTER / 8),
}

/**
 * A tuplet: [actual] notes played in the time of [normal] notes of [unit]. A triplet of eighths is 3 in the time of 2
 * eighths, a quarter's time; a duplet in 6/8 is 2 in the time of 3 eighths. Its notes need not all be its [unit]: a
 * triplet quarter and a triplet eighth make a triplet of eighths too.
 */
data class Tuplet(val actual: Int, val normal: Int, val unit: NoteValue) {
    init {
        require(actual in 2..MAX_NOTES && normal in 1..MAX_NOTES) { "a tuplet is 2 to 16 notes, was $actual:$normal" }
        require(actual != normal) { "$actual in the time of $normal isn't a tuplet" }
    }

    /** How long a whole group lasts: [normal] [unit]s. */
    val ticks: Int get() = normal * unit.ticks

    /** How long a whole group is as written, before it's fitted into [ticks]: [actual] [unit]s. */
    val writtenTicks: Int get() = actual * unit.ticks

    /** [written] ticks of plain notes, as they're played in this tuplet; null if that isn't a whole number of ticks. */
    fun played(written: Int): Int? = (written * normal).takeIf { it % actual == 0 }?.div(actual)

    companion object {
        const val MAX_NOTES = 16

        /** A triplet of [unit]s: three in the time of two. */
        fun triplet(unit: NoteValue) = Tuplet(actual = 3, normal = 2, unit)
    }
}

/**
 * A rhythmic length: a note value plus zero, one or two augmentation dots, and the [tuplet] it's played in, if any.
 * A triplet eighth is written as an eighth and lasts two thirds of one.
 */
data class Duration(val value: NoteValue, val dots: Int = 0, val tuplet: Tuplet? = null) {
    init {
        require(dots in 0..2) { "dots must be 0, 1 or 2, was $dots" }
        require(!(value == NoteValue.THIRTY_SECOND && dots > 1)) { "double-dotted 32nd notes are not supported" }
        require(tuplet == null || tuplet.played(writtenTicks) != null) {
            "a ${tuplet?.actual}:${tuplet?.normal} tuplet $value doesn't come to whole ticks"
        }
    }

    /** Length as written, in ticks, before any tuplet: each dot adds half of the previous amount. */
    val writtenTicks: Int
        get() {
            var total = value.ticks
            var add = value.ticks
            repeat(dots) {
                add /= 2
                total += add
            }
            return total
        }

    /** Length in ticks, as played: in a tuplet, its written length fitted to the tuplet. */
    val ticks: Int get() = tuplet?.played(writtenTicks) ?: writtenTicks

    /** This length without its tuplet. */
    val plain: Duration get() = if (tuplet == null) this else copy(tuplet = null)

    companion object {
        /**
         * Resolution of the internal time grid. 960 divides evenly by 2, 3 and 5, so triplets and quintuplets down
         * to 32nd notes come to whole ticks; septuplets don't.
         */
        const val TICKS_PER_QUARTER = 960

        val WHOLE = Duration(NoteValue.WHOLE)
        val HALF = Duration(NoteValue.HALF)
        val QUARTER = Duration(NoteValue.QUARTER)
        val EIGHTH = Duration(NoteValue.EIGHTH)
        val SIXTEENTH = Duration(NoteValue.SIXTEENTH)
        val THIRTY_SECOND = Duration(NoteValue.THIRTY_SECOND)
    }
}

/** Finding tuplet groups: the runs of events played in one tuplet. */
object Tuplets {
    /**
     * The tuplet groups among [events], one staff of a measure, as index ranges into [events]. Consecutive events in
     * the same tuplet form a group, closed when they fill its length; a different tuplet or a plain event closes one
     * early, as does the end of [events]. So two triplets in a row are two groups.
     */
    fun groups(events: List<Event>): List<IntRange> {
        val groups = mutableListOf<IntRange>()
        var start = -1
        var filled = 0
        events.forEachIndexed { i, event ->
            val tuplet = event.duration.tuplet
            if (start >= 0 && tuplet != events[start].duration.tuplet) {
                groups += start until i
                start = -1
            }
            if (tuplet == null) return@forEachIndexed
            if (start < 0) {
                start = i
                filled = 0
            }
            filled += event.duration.ticks
            if (filled >= tuplet.ticks) {
                groups += start..i
                start = -1
            }
        }
        if (start >= 0) groups += start..events.lastIndex
        return groups
    }

    /**
     * Whether the tuplet group [group] is drawn with a bracket, given the beamed groups among its events [beams] (as
     * [Beaming.groups] gives them): unless it's exactly one beamed group, whose beam shows what the number covers.
     */
    fun bracketed(group: IntRange, beams: List<List<Int>>): Boolean = beams.none { it == group.toList() }
}
