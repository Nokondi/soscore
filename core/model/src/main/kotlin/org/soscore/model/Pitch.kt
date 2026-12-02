package org.soscore.model

/** The seven note letters, in scale order starting from C. */
enum class Step { C, D, E, F, G, A, B }

/**
 * A written pitch.
 *
 * @param alter chromatic alteration in semitones, from [DOUBLE_FLAT] to [DOUBLE_SHARP].
 * @param octave scientific octave number; middle C is C4.
 */
data class Pitch(val step: Step, val octave: Int, val alter: Int = NATURAL) {
    init {
        require(alter in DOUBLE_FLAT..DOUBLE_SHARP) { "alter must be between -2 and 2, was $alter" }
    }

    /** Position on the diatonic scale, ignoring accidentals. C4 = 28, D4 = 29, and so on. */
    val diatonicIndex: Int get() = octave * STEPS_PER_OCTAVE + step.ordinal

    /** MIDI note number (middle C = 60). */
    val midi: Int get() = (octave + 1) * SEMITONES_PER_OCTAVE + SEMITONES_ABOVE_C[step.ordinal] + alter

    /** Moves the pitch by [steps] scale steps, keeping the same alteration. */
    fun transposeDiatonic(steps: Int): Pitch = fromDiatonicIndex(diatonicIndex + steps, alter)

    override fun toString(): String {
        val acc = when (alter) {
            DOUBLE_FLAT -> "bb"
            FLAT -> "b"
            SHARP -> "#"
            DOUBLE_SHARP -> "##"
            else -> ""
        }
        return "${step.name}$acc$octave"
    }

    companion object {
        const val DOUBLE_FLAT = -2
        const val FLAT = -1
        const val NATURAL = 0
        const val SHARP = 1
        const val DOUBLE_SHARP = 2

        /** The octaves a pitch can be in, as MusicXML allows: C0 to B9. */
        const val MIN_OCTAVE = 0
        const val MAX_OCTAVE = 9

        const val STEPS_PER_OCTAVE = 7
        const val SEMITONES_PER_OCTAVE = 12

        private val SEMITONES_ABOVE_C = intArrayOf(0, 2, 4, 5, 7, 9, 11)

        fun fromDiatonicIndex(index: Int, alter: Int = NATURAL): Pitch = Pitch(
            Step.entries[Math.floorMod(index, STEPS_PER_OCTAVE)],
            Math.floorDiv(index, STEPS_PER_OCTAVE),
            alter,
        )
    }
}
