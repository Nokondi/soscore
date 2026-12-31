package org.soscore.model

/** A chord symbol's root or bass: a letter, and its [alter]ation in semitones (-1 flat, 1 sharp). */
data class ChordNote(val step: Step, val alter: Int = 0) {
    init {
        require(alter in Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP) { "a chord's note is altered by two semitones at most" }
    }
}

/**
 * The kinds of chord a chord symbol names, as MusicXML lists them: triads, sevenths and their extensions, sixths,
 * suspensions, augmented sixths, and the rest. [NONE] is "no chord" (N.C.), which has no root.
 */
enum class ChordKind {
    MAJOR,
    MINOR,
    AUGMENTED,
    DIMINISHED,
    DOMINANT,
    MAJOR_SEVENTH,
    MINOR_SEVENTH,
    DIMINISHED_SEVENTH,
    AUGMENTED_SEVENTH,
    HALF_DIMINISHED,
    MAJOR_MINOR,
    MAJOR_SIXTH,
    MINOR_SIXTH,
    DOMINANT_NINTH,
    MAJOR_NINTH,
    MINOR_NINTH,
    DOMINANT_11TH,
    MAJOR_11TH,
    MINOR_11TH,
    DOMINANT_13TH,
    MAJOR_13TH,
    MINOR_13TH,
    SUSPENDED_SECOND,
    SUSPENDED_FOURTH,
    NEAPOLITAN,
    ITALIAN,
    FRENCH,
    GERMAN,
    PEDAL,
    POWER,
    TRISTAN,
    OTHER,
    NONE,
}

/** How a chord symbol changes one note of its chord: adds it, alters it, or leaves it out. */
enum class DegreeChange { ADD, ALTER, SUBTRACT }

/** A note of a chord symbol's chord, by its degree above the root ([value], 2 to 13), [alter]ed and [change]d. */
data class ChordDegree(val value: Int, val alter: Int = 0, val change: DegreeChange = DegreeChange.ADD)
