package org.soscore.editing

import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score

/**
 * A chord symbol suggested for the notes already written at a beat: the chord they spell, named from their own
 * spellings (a written D♯ makes a D♯ chord, not an E♭ one), over their lowest note if that isn't the root ("C/E").
 * Only chords of three or more different notes that make a triad, a seventh, a sixth, a suspension, an added ninth or a
 * ninth are named; anything else, a melody alone or an interval, suggests nothing.
 */
object ChordGuess {
    /**
     * The chord symbol the notes on [place]'s part spell at [place], on every staff (a piano's left hand too): those
     * sounding as the beat starts, or failing those, all that sound in the beat, as in a broken chord. Only where a
     * note starts in the beat: a chord held from the beat before isn't suggested again.
     */
    fun at(score: Score, place: ChordPlace): ChordSymbol? {
        val beat = NoteValue.WHOLE.ticks / score.timeAt(place.part, place.measure).beatType
        val end = (place.tick / beat + 1) * beat
        if (sounding(score, place, place.tick, end, started = true).isEmpty()) return null
        return of(sounding(score, place, place.tick, place.tick + 1)) ?: of(sounding(score, place, place.tick, end))
    }

    /** The chord symbol [pitches] spell, or null. */
    fun of(pitches: List<Pitch>): ChordSymbol? {
        if (pitches.map { it.midi.mod(OCTAVE) }.distinct().size < MIN_NOTES) return null
        val low = pitches.minBy { it.midi }
        // Each pitch class, spelled as its lowest note is written; the bass first, as the likeliest root.
        val spelled = pitches.sortedBy { it.midi }.distinctBy { it.midi.mod(OCTAVE) }
        val classes = spelled.map { it.midi.mod(OCTAVE) }.toSet()
        // Whole chords before those leaving their fifth out; in each, rooted on the bass if they can be (C E G A is
        // C6, not Am7/C), else on the lowest note they can be.
        val (whole, fifthless) = SHAPES.partition { !it.noFifth }
        val (root, shape) = listOf(whole, fifthless).firstNotNullOfOrNull { shapes ->
            spelled.firstNotNullOfOrNull { r ->
                val intervals = classes.map { (it - r.midi).mod(OCTAVE) }.toSet()
                shapes.firstOrNull { it.intervals == intervals }?.let { r to it }
            }
        } ?: return null
        val bass = ChordNote(low.step, low.alter).takeIf { low.midi.mod(OCTAVE) != root.midi.mod(OCTAVE) }
        return ChordSymbol(ChordNote(root.step, root.alter), shape.kind, degrees = shape.degrees, bass = bass)
    }

    /**
     * The pitches on [place]'s part sounding from [from] to [until] ticks into its measure: only those that start
     * then, if [started].
     */
    private fun sounding(
        score: Score,
        place: ChordPlace,
        from: Int,
        until: Int,
        started: Boolean = false,
    ): List<Pitch> = score.parts[place.part].measures[place.measure].staves.flatMap { staff ->
        val starts = staff.events.runningFold(0) { t, e -> t + e.duration.ticks }
        staff.events.indices
            .filter { starts[it] < until && starts[it + 1] > from && (!started || starts[it] >= from) }
            .mapNotNull { staff.events[it] as? NoteEvent }
            .flatMap { e -> e.notes.map { it.pitch } }
    }

    /** A chord's [intervals] above its root, in semitones; [noFifth] if it's a chord usually played without one. */
    private class Shape(
        val kind: ChordKind,
        val intervals: Set<Int>,
        val degrees: List<ChordDegree> = emptyList(),
        val noFifth: Boolean = false,
    )

    private const val OCTAVE = 12
    private const val MIN_NOTES = 3

    // Semitones above the root.
    private const val NINTH = 2
    private const val MINOR_THIRD = 3
    private const val THIRD = 4
    private const val FOURTH = 5
    private const val FLAT_FIFTH = 6
    private const val FIFTH = 7
    private const val SHARP_FIFTH = 8
    private const val SIXTH = 9
    private const val SEVENTH = 10
    private const val MAJOR_SEVENTH = 11

    private val SHAPES: List<Shape> = buildList {
        add(Shape(ChordKind.MAJOR, setOf(0, THIRD, FIFTH)))
        add(Shape(ChordKind.MINOR, setOf(0, MINOR_THIRD, FIFTH)))
        add(Shape(ChordKind.DIMINISHED, setOf(0, MINOR_THIRD, FLAT_FIFTH)))
        add(Shape(ChordKind.AUGMENTED, setOf(0, THIRD, SHARP_FIFTH)))
        add(Shape(ChordKind.SUSPENDED_FOURTH, setOf(0, FOURTH, FIFTH)))
        add(Shape(ChordKind.SUSPENDED_SECOND, setOf(0, NINTH, FIFTH)))
        val sevenths = listOf(
            ChordKind.DOMINANT to setOf(0, THIRD, FIFTH, SEVENTH),
            ChordKind.MAJOR_SEVENTH to setOf(0, THIRD, FIFTH, MAJOR_SEVENTH),
            ChordKind.MINOR_SEVENTH to setOf(0, MINOR_THIRD, FIFTH, SEVENTH),
            ChordKind.MAJOR_MINOR to setOf(0, MINOR_THIRD, FIFTH, MAJOR_SEVENTH),
            ChordKind.DOMINANT_NINTH to setOf(0, THIRD, FIFTH, SEVENTH, NINTH),
            ChordKind.MAJOR_NINTH to setOf(0, THIRD, FIFTH, MAJOR_SEVENTH, NINTH),
            ChordKind.MINOR_NINTH to setOf(0, MINOR_THIRD, FIFTH, SEVENTH, NINTH),
        )
        for ((kind, intervals) in sevenths) {
            add(Shape(kind, intervals))
            add(Shape(kind, intervals - FIFTH, noFifth = true))
        }
        add(Shape(ChordKind.HALF_DIMINISHED, setOf(0, MINOR_THIRD, FLAT_FIFTH, SEVENTH)))
        add(Shape(ChordKind.DIMINISHED_SEVENTH, setOf(0, MINOR_THIRD, FLAT_FIFTH, SIXTH)))
        add(Shape(ChordKind.AUGMENTED_SEVENTH, setOf(0, THIRD, SHARP_FIFTH, SEVENTH)))
        add(Shape(ChordKind.MAJOR_SIXTH, setOf(0, THIRD, FIFTH, SIXTH)))
        add(Shape(ChordKind.MINOR_SIXTH, setOf(0, MINOR_THIRD, FIFTH, SIXTH)))
        add(Shape(ChordKind.MAJOR, setOf(0, THIRD, FIFTH, NINTH), listOf(ChordDegree(NINTH_DEGREE))))
        add(Shape(ChordKind.MINOR, setOf(0, MINOR_THIRD, FIFTH, NINTH), listOf(ChordDegree(NINTH_DEGREE))))
    }

    private const val NINTH_DEGREE = 9
}
