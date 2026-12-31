package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Pitch
import org.soscore.model.Step

/** Sizes for chord symbols, in staff spaces. */
internal object ChordMetrics {
    /** The root's and bass's size; the kind's, a fraction of it, and how far it's raised. */
    const val SIZE = 2f
    const val SMALL = 0.7f
    const val RAISE = 0.6f

    /** Sharps and flats: their scale, and how far above the baseline they sit, at full size and small. */
    const val ACCIDENTAL_SCALE = 0.6f
    const val ACCIDENTAL_RAISE = 0.65f

    /** The least distance from the staff's top line to a chord symbol's foot, and its gap above what's below. */
    const val ABOVE_STAFF = 1.5f
    const val GAP = 0.8f

    /** The least room after a chord symbol before the next. */
    const val ROOM = 1f

    /** The room either side of a sharp or flat, so it meets neither the letter nor the number beside it. */
    const val SIGN_PAD = 0.12f

    /**
     * Widths of characters, as fractions of the text's size: capitals are wider, and a slash narrower, than the
     * average [TextMetrics] allows, which would set a sign over the letter before it or leave a gap after "/".
     */
    const val CAPITAL = 0.7f
    const val WIDE = 0.88f
    const val LOWER = 0.5f
    const val NARROW = 0.38f
    const val OTHER = 0.55f
}

/** A piece of a chord symbol as it's drawn: [Words] at full size or [small] and raised, or a sharp or flat. */
internal sealed interface ChordPiece {
    val small: Boolean
    val width: Float

    data class Words(val text: String, override val small: Boolean) : ChordPiece {
        override val width: Float
            get() = size(small) * text.sumOf { ch ->
                when {
                    ch in "mwMW" -> ChordMetrics.WIDE
                    ch.isUpperCase() -> ChordMetrics.CAPITAL
                    ch.isLowerCase() -> ChordMetrics.LOWER
                    ch in "/()." -> ChordMetrics.NARROW
                    else -> ChordMetrics.OTHER
                }.toDouble()
            }.toFloat()
    }

    data class Accidental(val alter: Int, override val small: Boolean) : ChordPiece {
        val glyph: Glyph get() = ACCIDENTAL_GLYPHS.getValue(alter)
        val scale: Float get() = ChordMetrics.ACCIDENTAL_SCALE * if (small) ChordMetrics.SMALL else 1f
        override val width: Float get() = Bravura.metrics(glyph).advance * scale + 2 * ChordMetrics.SIGN_PAD
    }

    companion object {
        fun size(small: Boolean): Float = ChordMetrics.SIZE * if (small) ChordMetrics.SMALL else 1f
    }
}

/**
 * Chord symbols as lead sheets set them: the root, its sharp or flat as Bravura's sign; the kind (as the file writes
 * it, or as most lead sheets abbreviate it: "m7", "maj7", "dim", "sus4") and any added or altered notes after it,
 * smaller and raised; then "/" and the bass, for a slash chord or an inversion ("C/E", a C major chord's first
 * inversion).
 */
internal object ChordText {
    fun pieces(c: ChordSymbol): List<ChordPiece> {
        val root = c.root ?: return listOf(ChordPiece.Words(c.text ?: "N.C.", small = false))
        val suffix = (c.text ?: KINDS.getValue(c.kind)) + c.degrees.joinToString("") { degree(it) }
        val bass = c.bass ?: inversionBass(c, root)
        return note(root) + split(suffix) + bass?.let { listOf(ChordPiece.Words("/", false)) + note(it) }.orEmpty()
    }

    fun width(c: ChordSymbol): Float = pieces(c).sumOf { it.width.toDouble() }.toFloat()

    private fun note(n: ChordNote): List<ChordPiece> = listOfNotNull(
        ChordPiece.Words(n.step.name, small = false),
        n.alter.takeIf { it != 0 }?.let { ChordPiece.Accidental(it, small = false) },
    )

    /** [text], small and raised, its sharps and flats ("♭5") drawn as Bravura's signs. */
    private fun split(text: String): List<ChordPiece> {
        val pieces = mutableListOf<ChordPiece>()
        val words = StringBuilder()
        for (ch in text) {
            val alter = SIGNS[ch]
            if (alter == null) {
                words.append(ch)
                continue
            }
            if (words.isNotEmpty()) pieces += ChordPiece.Words(words.toString(), small = true)
            words.clear()
            pieces += ChordPiece.Accidental(alter, small = true)
        }
        if (words.isNotEmpty()) pieces += ChordPiece.Words(words.toString(), small = true)
        return pieces
    }

    private fun degree(d: ChordDegree): String {
        val sign = DEGREE_SIGNS[d.alter].orEmpty()
        return when (d.change) {
            DegreeChange.ALTER -> "${sign.ifEmpty { "♮" }}${d.value}"
            DegreeChange.ADD -> "add$sign${d.value}"
            DegreeChange.SUBTRACT -> "no${d.value}"
        }
    }

    /**
     * The bass of [c]'s inversion, drawn as a slash chord: its third, fifth or seventh above [root], spelled from the
     * root's letter; null in root position, or where the chord has no such note (a triad's third inversion).
     */
    internal fun inversionBass(c: ChordSymbol, root: ChordNote): ChordNote? {
        // The third, fifth or seventh: that many letters above the root.
        val (steps, semitones) = when (c.inversion) {
            FIRST -> THIRD_STEPS to third(c.kind)
            SECOND -> FIFTH_STEPS to fifth(c.kind)
            THIRD -> SEVENTH_STEPS to (seventh(c.kind) ?: return null)
            else -> return null
        }
        val letter = Step.entries[(root.step.ordinal + steps) % Step.entries.size]
        val natural = (NATURALS.getValue(letter) - NATURALS.getValue(root.step) + OCTAVE) % OCTAVE
        val alter = ((root.alter + semitones - natural + OCTAVE + OCTAVE / 2) % OCTAVE) - OCTAVE / 2
        return ChordNote(letter, alter.coerceIn(Pitch.DOUBLE_FLAT, Pitch.DOUBLE_SHARP))
    }

    private fun third(kind: ChordKind): Int = if (kind in MINOR_THIRDS) MINOR_THIRD else MAJOR_THIRD

    private fun fifth(kind: ChordKind): Int = when (kind) {
        ChordKind.DIMINISHED, ChordKind.DIMINISHED_SEVENTH, ChordKind.HALF_DIMINISHED -> DIMINISHED_FIFTH
        ChordKind.AUGMENTED, ChordKind.AUGMENTED_SEVENTH -> AUGMENTED_FIFTH
        else -> PERFECT_FIFTH
    }

    private fun seventh(kind: ChordKind): Int? = when (kind) {
        ChordKind.MAJOR_SEVENTH, ChordKind.MAJOR_MINOR, ChordKind.MAJOR_NINTH, ChordKind.MAJOR_11TH,
        ChordKind.MAJOR_13TH,
        -> MAJOR_SEVENTH

        ChordKind.DIMINISHED_SEVENTH -> DIMINISHED_SEVENTH

        ChordKind.DOMINANT, ChordKind.MINOR_SEVENTH, ChordKind.HALF_DIMINISHED, ChordKind.AUGMENTED_SEVENTH,
        ChordKind.DOMINANT_NINTH, ChordKind.MINOR_NINTH, ChordKind.DOMINANT_11TH, ChordKind.MINOR_11TH,
        ChordKind.DOMINANT_13TH, ChordKind.MINOR_13TH,
        -> MINOR_SEVENTH

        else -> null
    }

    private val MINOR_THIRDS = setOf(
        ChordKind.MINOR, ChordKind.DIMINISHED, ChordKind.MINOR_SEVENTH, ChordKind.DIMINISHED_SEVENTH,
        ChordKind.HALF_DIMINISHED, ChordKind.MAJOR_MINOR, ChordKind.MINOR_SIXTH, ChordKind.MINOR_NINTH,
        ChordKind.MINOR_11TH, ChordKind.MINOR_13TH,
    )

    private const val FIRST = 1
    private const val SECOND = 2
    private const val THIRD = 3
    private const val THIRD_STEPS = 2
    private const val FIFTH_STEPS = 4
    private const val SEVENTH_STEPS = 6
    private const val OCTAVE = 12
    private const val MINOR_THIRD = 3
    private const val MAJOR_THIRD = 4
    private const val DIMINISHED_FIFTH = 6
    private const val PERFECT_FIFTH = 7
    private const val AUGMENTED_FIFTH = 8
    private const val DIMINISHED_SEVENTH = 9
    private const val MINOR_SEVENTH = 10
    private const val MAJOR_SEVENTH = 11

    /** Each letter's semitones above C. */
    private val NATURALS = mapOf(
        Step.C to 0,
        Step.D to 2,
        Step.E to 4,
        Step.F to 5,
        Step.G to 7,
        Step.A to 9,
        Step.B to 11,
    )

    /** The signs read in a kind's text as sharps and flats, and drawn as Bravura's. */
    private val SIGNS = mapOf('♭' to -1, '♮' to 0, '♯' to 1)

    /** Each alteration of a degree, as it's written before the degree: a double flat as two flats. */
    private val DEGREE_SIGNS = mapOf(-2 to "♭♭", -1 to "♭", 0 to "", 1 to "♯", 2 to "♯♯")

    /** Each kind as most lead sheets abbreviate it, where the file doesn't say. */
    internal val KINDS = mapOf(
        ChordKind.MAJOR to "",
        ChordKind.MINOR to "m",
        ChordKind.AUGMENTED to "+",
        ChordKind.DIMINISHED to "dim",
        ChordKind.DOMINANT to "7",
        ChordKind.MAJOR_SEVENTH to "maj7",
        ChordKind.MINOR_SEVENTH to "m7",
        ChordKind.DIMINISHED_SEVENTH to "dim7",
        ChordKind.AUGMENTED_SEVENTH to "+7",
        ChordKind.HALF_DIMINISHED to "m7♭5",
        ChordKind.MAJOR_MINOR to "m(maj7)",
        ChordKind.MAJOR_SIXTH to "6",
        ChordKind.MINOR_SIXTH to "m6",
        ChordKind.DOMINANT_NINTH to "9",
        ChordKind.MAJOR_NINTH to "maj9",
        ChordKind.MINOR_NINTH to "m9",
        ChordKind.DOMINANT_11TH to "11",
        ChordKind.MAJOR_11TH to "maj11",
        ChordKind.MINOR_11TH to "m11",
        ChordKind.DOMINANT_13TH to "13",
        ChordKind.MAJOR_13TH to "maj13",
        ChordKind.MINOR_13TH to "m13",
        ChordKind.SUSPENDED_SECOND to "sus2",
        ChordKind.SUSPENDED_FOURTH to "sus4",
        ChordKind.NEAPOLITAN to "N6",
        ChordKind.ITALIAN to "It+6",
        ChordKind.FRENCH to "Fr+6",
        ChordKind.GERMAN to "Ger+6",
        ChordKind.PEDAL to "ped",
        ChordKind.POWER to "5",
        ChordKind.TRISTAN to "Tristan",
        ChordKind.OTHER to "",
        ChordKind.NONE to "N.C.",
    )
}

/** Bravura's sign for each alteration, drawn in a chord symbol. */
private val ACCIDENTAL_GLYPHS = mapOf(
    Pitch.DOUBLE_FLAT to Glyph.AccidentalDoubleFlat,
    Pitch.FLAT to Glyph.AccidentalFlat,
    Pitch.NATURAL to Glyph.AccidentalNatural,
    Pitch.SHARP to Glyph.AccidentalSharp,
    Pitch.DOUBLE_SHARP to Glyph.AccidentalDoubleSharp,
)

/**
 * The room each column of a measure needs after it for the chord symbols at its moment, or within its time, on any
 * of [staves], whose columns start at [starts] ticks: a chord symbol's width and a gap, so the next doesn't meet it.
 */
internal fun chordRoom(staves: List<StaffInput>, starts: List<Int>): Map<Int, Float> {
    val room = HashMap<Int, Float>()
    for (input in staves) {
        val chords = input.measure?.directions.orEmpty().filter { it.staff == input.staffInPart }
        for (d in chords) {
            val chord = d.content as? ChordSymbol ?: continue
            val column = starts.indexOfLast { it <= d.offset }.coerceAtLeast(0)
            room.merge(column, ChordText.width(chord) + ChordMetrics.ROOM, ::maxOf)
        }
    }
    return room
}

/** A chord symbol's tap target, and the moment it's at in the score's time, to put it in reading order. */
internal class ChordHit(val tick: Int, val hit: HitTarget)
