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

/** A rhythmic length: a note value plus zero, one or two augmentation dots. */
data class Duration(val value: NoteValue, val dots: Int = 0) {
    init {
        require(dots in 0..2) { "dots must be 0, 1 or 2, was $dots" }
        require(!(value == NoteValue.THIRTY_SECOND && dots > 1)) { "double-dotted 32nd notes are not supported" }
    }

    /** Length in ticks. Each dot adds half of the previous amount. */
    val ticks: Int
        get() {
            var total = value.ticks
            var add = value.ticks
            repeat(dots) {
                add /= 2
                total += add
            }
            return total
        }

    companion object {
        /**
         * Resolution of the internal time grid. 960 divides evenly by 2, 3 and 5,
         * so triplets and quintuplets of 32nd notes can be added later without changing it.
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
