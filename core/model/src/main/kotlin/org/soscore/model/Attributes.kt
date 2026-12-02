package org.soscore.model

/**
 * Clefs supported in v1.
 *
 * @param bottomLine the pitch of the bottom staff line when this clef is in effect.
 */
enum class Clef(val bottomLine: Pitch) {
    TREBLE(Pitch(Step.E, 4)),
    BASS(Pitch(Step.G, 2)),
    ALTO(Pitch(Step.F, 3)),
    TENOR(Pitch(Step.D, 3)),
    ;

    /**
     * Staff position of [pitch]: 0 is the bottom line, 1 the first space, 8 the top line.
     * Negative is below the staff.
     */
    fun staffStep(pitch: Pitch): Int = pitch.diatonicIndex - bottomLine.diatonicIndex

    /** The natural pitch written at [staffStep]. */
    fun pitchAt(staffStep: Int): Pitch = Pitch.fromDiatonicIndex(bottomLine.diatonicIndex + staffStep)
}

enum class KeyMode { MAJOR, MINOR }

/**
 * A key signature, counted around the circle of fifths:
 * positive numbers are sharps, negative numbers are flats (e.g. 2 = D major, -3 = E-flat major).
 * [mode] doesn't change what is drawn (2 sharps is D major or B minor); it records which key is meant.
 */
data class KeySignature(val fifths: Int, val mode: KeyMode = KeyMode.MAJOR) {
    init {
        require(fifths in -MAX_ACCIDENTALS..MAX_ACCIDENTALS) { "fifths must be between -7 and 7, was $fifths" }
    }

    /** The steps altered by this key, in the order they are written. */
    val alteredSteps: List<Step>
        get() = if (fifths >= 0) SHARP_ORDER.take(fifths) else FLAT_ORDER.take(-fifths)

    /** The alteration this key applies to [step]: sharp, flat or natural. */
    fun alterFor(step: Step): Int = when {
        fifths > 0 && step in SHARP_ORDER.take(fifths) -> Pitch.SHARP
        fifths < 0 && step in FLAT_ORDER.take(-fifths) -> Pitch.FLAT
        else -> Pitch.NATURAL
    }

    companion object {
        /** A key signature has at most seven sharps or seven flats. */
        const val MAX_ACCIDENTALS = 7

        val SHARP_ORDER = listOf(Step.F, Step.C, Step.G, Step.D, Step.A, Step.E, Step.B)
        val FLAT_ORDER = SHARP_ORDER.reversed()
        val C_MAJOR = KeySignature(0)
    }
}

/** How a time signature is drawn. */
enum class TimeSymbol { NUMBERS, COMMON, CUT }

/** A time signature such as 4/4 or 6/8. */
data class TimeSignature(val beats: Int, val beatType: Int, val symbol: TimeSymbol = TimeSymbol.NUMBERS) {
    init {
        require(beats in 1..MAX_BEATS) { "beats must be from 1 to $MAX_BEATS, was $beats" }
        require(beatType in BEAT_TYPES) { "beatType must be a power of two up to 32, was $beatType" }
        require(symbol != TimeSymbol.COMMON || (beats to beatType) == COMMON_TIME) { "common time must be 4/4" }
        require(symbol != TimeSymbol.CUT || (beats to beatType) == CUT_TIME) { "cut time must be 2/2" }
    }

    /** Length of a full measure in ticks. */
    val measureTicks: Int get() = beats * (NoteValue.WHOLE.ticks / beatType)

    companion object {
        /** The most beats a measure can have: far more than music uses, and few enough to count in ticks. */
        const val MAX_BEATS = 999

        /** Allowed bottom numbers: whole note through 32nd note. */
        private val BEAT_TYPES = setOf(1, 2, 4, 8, 16, 32)
        private val COMMON_TIME = 4 to 4
        private val CUT_TIME = 2 to 2

        val COMMON = TimeSignature(4, 4, TimeSymbol.COMMON)
        val CUT = TimeSignature(2, 2, TimeSymbol.CUT)
        val FOUR_FOUR = TimeSignature(4, 4)
    }
}
