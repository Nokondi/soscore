package org.soscore.layout

import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.KeySignature
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Step

/** Engraving conventions that don't depend on the font. */
internal object NotationRules {

    /** Staff positions of key-signature accidentals, in the order they are written. */
    fun keySignatureSteps(clef: Clef, key: KeySignature): List<Int> {
        val count = kotlin.math.abs(key.fifths)
        val table = if (key.fifths >= 0) SHARP_STEPS.getValue(clef) else FLAT_STEPS.getValue(clef)
        return table.take(count)
    }

    /**
     * Staff positions of the naturals that cancel [old]'s accidentals when the key changes to [new], in the
     * order [old] wrote them. Accidentals [new] keeps aren't cancelled: 3 sharps to 1 sharp cancels the
     * last two. Changing between sharps and flats, or to C major, cancels them all.
     */
    fun keyCancellationSteps(clef: Clef, old: KeySignature, new: KeySignature): List<Int> {
        val sameKind = (old.fifths > 0 && new.fifths > 0) || (old.fifths < 0 && new.fifths < 0)
        val kept = if (sameKind) kotlin.math.abs(new.fifths) else 0
        return keySignatureSteps(clef, old).drop(kept)
    }

    private val SHARP_STEPS = mapOf(
        Clef.TREBLE to listOf(8, 5, 9, 6, 3, 7, 4),
        Clef.BASS to listOf(6, 3, 7, 4, 1, 5, 2),
        Clef.ALTO to listOf(7, 4, 8, 5, 2, 6, 3),
        // Tenor clef sharps start low to stay inside the staff.
        Clef.TENOR to listOf(2, 6, 3, 7, 4, 8, 5),
    )

    private val FLAT_STEPS = mapOf(
        Clef.TREBLE to listOf(4, 7, 3, 6, 2, 5, 1),
        Clef.BASS to listOf(2, 5, 1, 4, 0, 3, -1),
        Clef.ALTO to listOf(3, 6, 2, 5, 1, 4, 0),
        Clef.TENOR to listOf(5, 8, 4, 7, 3, 6, 2),
    )

    fun clefGlyph(clef: Clef): Glyph = when (clef) {
        Clef.TREBLE -> Glyph.GClef
        Clef.BASS -> Glyph.FClef
        Clef.ALTO, Clef.TENOR -> Glyph.CClef
    }

    private val G4 = Pitch(Step.G, 4)
    private val F3 = Pitch(Step.F, 3)
    private val MIDDLE_C = Pitch(Step.C, 4)

    /** Staff position of the line the clef glyph is centred on (G line, F line, or C line). */
    fun clefStep(clef: Clef): Int = when (clef) {
        Clef.TREBLE -> clef.staffStep(G4)
        Clef.BASS -> clef.staffStep(F3)
        Clef.ALTO, Clef.TENOR -> clef.staffStep(MIDDLE_C)
    }

    fun accidentalGlyph(alter: Int): Glyph = when (alter) {
        Pitch.DOUBLE_FLAT -> Glyph.AccidentalDoubleFlat
        Pitch.FLAT -> Glyph.AccidentalFlat
        Pitch.NATURAL -> Glyph.AccidentalNatural
        Pitch.SHARP -> Glyph.AccidentalSharp
        Pitch.DOUBLE_SHARP -> Glyph.AccidentalDoubleSharp
        else -> error("unsupported alter $alter")
    }

    fun noteheadGlyph(value: NoteValue): Glyph = when (value) {
        NoteValue.WHOLE -> Glyph.NoteheadWhole
        NoteValue.HALF -> Glyph.NoteheadHalf
        else -> Glyph.NoteheadBlack
    }

    fun restGlyph(value: NoteValue): Glyph = when (value) {
        NoteValue.WHOLE -> Glyph.RestWhole
        NoteValue.HALF -> Glyph.RestHalf
        NoteValue.QUARTER -> Glyph.RestQuarter
        NoteValue.EIGHTH -> Glyph.Rest8th
        NoteValue.SIXTEENTH -> Glyph.Rest16th
        NoteValue.THIRTY_SECOND -> Glyph.Rest32nd
    }

    fun flagGlyph(value: NoteValue, stemUp: Boolean): Glyph? = when (value) {
        NoteValue.EIGHTH -> if (stemUp) Glyph.Flag8thUp else Glyph.Flag8thDown
        NoteValue.SIXTEENTH -> if (stemUp) Glyph.Flag16thUp else Glyph.Flag16thDown
        NoteValue.THIRTY_SECOND -> if (stemUp) Glyph.Flag32ndUp else Glyph.Flag32ndDown
        else -> null
    }

    fun timeSigDigit(digit: Int): Glyph = Glyph.entries.first { it.name == "TimeSig$digit" }

    /** Stems point down when the notes sit mostly on or above the middle line. */
    fun stemUp(staffSteps: List<Int>): Boolean = staffSteps.min() + staffSteps.max() < 2 * Staff.MIDDLE_LINE

    /**
     * Horizontal space allotted to an event, in staff spaces, before justification.
     * Grows with duration but less than proportionally, as in traditional engraving.
     */
    fun spacingFor(duration: Duration): Float {
        val quarters = duration.ticks.toFloat() / Duration.TICKS_PER_QUARTER
        return MIN_SPACING + SPACING_PER_SQRT_QUARTER * kotlin.math.sqrt(quarters)
    }

    private const val MIN_SPACING = 1.2f
    private const val SPACING_PER_SQRT_QUARTER = 2.0f
}

/**
 * Tracks which accidentals are in force within one measure, to decide which notes
 * need a written accidental. An accidental applies to the same staff position
 * until the end of the measure.
 */
internal class AccidentalState(private val key: KeySignature) {
    private val inForce = HashMap<Int, Int>()

    /** The accidental to write for [pitch], or null if none is needed. Updates the state. */
    fun accidentalFor(pitch: Pitch): Int? {
        val current = inForce[pitch.diatonicIndex] ?: key.alterFor(pitch.step)
        if (current == pitch.alter) return null
        inForce[pitch.diatonicIndex] = pitch.alter
        return pitch.alter
    }
}
