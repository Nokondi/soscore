package org.soscore.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PitchTest {
    @Test
    fun `middle C has midi 60`() {
        assertEquals(60, Pitch(Step.C, 4).midi)
        assertEquals(61, Pitch(Step.C, 4, alter = 1).midi)
        assertEquals(69, Pitch(Step.A, 4).midi)
    }

    @Test
    fun `diatonic transposition crosses octaves`() {
        assertEquals(Pitch(Step.C, 5), Pitch(Step.B, 4).transposeDiatonic(1))
        assertEquals(Pitch(Step.B, 3, -1), Pitch(Step.C, 4, -1).transposeDiatonic(-1))
        assertEquals(Pitch(Step.E, 5), Pitch(Step.E, 4).transposeDiatonic(7))
    }

    @Test
    fun `alter is limited to double accidentals`() {
        assertFailsWith<IllegalArgumentException> { Pitch(Step.C, 4, alter = 3) }
    }
}

class DurationTest {
    @Test
    fun `dots add half of the previous value`() {
        assertEquals(960, Duration.QUARTER.ticks)
        assertEquals(1440, Duration(NoteValue.QUARTER, dots = 1).ticks)
        assertEquals(1680, Duration(NoteValue.QUARTER, dots = 2).ticks)
        assertEquals(180, Duration(NoteValue.THIRTY_SECOND, dots = 1).ticks)
    }
}

class ClefTest {
    @Test
    fun `staff steps count from the bottom line`() {
        assertEquals(0, Clef.TREBLE.staffStep(Pitch(Step.E, 4)))
        assertEquals(8, Clef.TREBLE.staffStep(Pitch(Step.F, 5)))
        assertEquals(-2, Clef.TREBLE.staffStep(Pitch(Step.C, 4)))
        assertEquals(4, Clef.BASS.staffStep(Pitch(Step.D, 3)))
        assertEquals(4, Clef.ALTO.staffStep(Pitch(Step.C, 4)))
        assertEquals(6, Clef.TENOR.staffStep(Pitch(Step.C, 4)))
    }

    @Test
    fun `pitchAt is the inverse of staffStep`() {
        for (clef in Clef.entries) {
            for (step in -6..14) {
                assertEquals(step, clef.staffStep(clef.pitchAt(step)))
            }
        }
    }
}

class KeyAndTimeTest {
    @Test
    fun `key signatures alter the right steps`() {
        val dMajor = KeySignature(2)
        assertEquals(listOf(Step.F, Step.C), dMajor.alteredSteps)
        assertEquals(1, dMajor.alterFor(Step.F))
        assertEquals(0, dMajor.alterFor(Step.G))
        val eFlatMajor = KeySignature(-3)
        assertEquals(listOf(Step.B, Step.E, Step.A), eFlatMajor.alteredSteps)
        assertEquals(-1, eFlatMajor.alterFor(Step.A))
    }

    @Test
    fun `measure length follows the time signature`() {
        assertEquals(3840, TimeSignature(4, 4).measureTicks)
        assertEquals(2880, TimeSignature(6, 8).measureTicks)
        assertEquals(3840, TimeSignature(2, 2).measureTicks)
    }
}
