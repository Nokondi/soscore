package org.soscore.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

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

    @Test
    fun `minor keys alter the same steps as their relative major`() {
        val bMinor = KeySignature(2, KeyMode.MINOR)
        assertEquals(KeySignature(2).alteredSteps, bMinor.alteredSteps)
        assertNotEquals(KeySignature(2), bMinor)
    }
}

class MeasureTest {
    private fun id(name: String) = ElementId(name)
    private fun rest(d: Duration) = RestEvent(id("r"), d)

    @Test
    fun `a grand staff measure is as long as its longest staff`() {
        val m = Measure(
            id("m"),
            listOf(StaffMeasure(listOf(rest(Duration.HALF))), StaffMeasure(listOf(rest(Duration.WHOLE)), Clef.BASS)),
        )
        assertEquals(Duration.WHOLE.ticks, m.ticks)
        assertEquals(Duration.HALF.ticks, m.staves[0].ticks)
    }

    @Test
    fun `clefs and events are set per staff`() {
        val m = Measure(id("m"), listOf(StaffMeasure(emptyList()), StaffMeasure(emptyList())))
        val changed = m.withClef(Clef.BASS, staff = 1).withEvents(listOf(rest(Duration.WHOLE)), staff = 0)
        assertEquals(listOf(null, Clef.BASS), changed.staves.map { it.clef })
        assertEquals(listOf(1, 0), changed.staves.map { it.events.size })
    }

    @Test
    fun `every measure of a part has the part's number of staves`() {
        val one = Measure.singleStaff(id("m1"), emptyList())
        val two = Measure(id("m2"), listOf(StaffMeasure(emptyList()), StaffMeasure(emptyList())))
        Part(id("piano"), "Piano", listOf(two), staves = 2)
        assertFailsWith<IllegalArgumentException> { Part(id("piano"), "Piano", listOf(two, one), staves = 2) }
        assertFailsWith<IllegalArgumentException> { Part(id("p"), "Organ", emptyList(), staves = 3) }
    }

    @Test
    fun `directions must be on a staff the measure has`() {
        val forte = DirectionContent.Dynamic(DynamicMark.F)
        Measure.singleStaff(id("m"), emptyList()).copy(directions = listOf(Direction(id("d"), 0, forte)))
        assertFailsWith<IllegalArgumentException> {
            Measure.singleStaff(id("m"), emptyList()).copy(directions = listOf(Direction(id("d"), 0, forte, staff = 1)))
        }
    }

    @Test
    fun `tempo marks need text or a complete metronome mark`() {
        DirectionContent.Tempo("Allegro")
        DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = 120)
        DirectionContent.Tempo("Andante", Duration(NoteValue.QUARTER, dots = 1), 60)
        assertFailsWith<IllegalArgumentException> { DirectionContent.Tempo(beat = Duration.QUARTER) }
        assertFailsWith<IllegalArgumentException> { DirectionContent.Tempo() }
        assertFailsWith<IllegalArgumentException> { DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = 0) }
    }
}

class AccidentalStateTest {
    @Test
    fun `notes in the key need no accidental`() {
        val s = AccidentalState(KeySignature(2))
        assertNull(s.accidentalFor(Pitch(Step.F, 4, 1)))
        assertNull(s.accidentalFor(Pitch(Step.G, 4)))
    }

    @Test
    fun `accidentals carry through the measure and are cancelled by naturals`() {
        val s = AccidentalState(KeySignature.C_MAJOR)
        assertEquals(1, s.accidentalFor(Pitch(Step.F, 4, 1)))
        assertNull(s.accidentalFor(Pitch(Step.F, 4, 1)))
        assertEquals(0, s.accidentalFor(Pitch(Step.F, 4)))
        // A different octave is a different staff position.
        assertNull(s.accidentalFor(Pitch(Step.F, 5)))
    }

    @Test
    fun `leaving the key needs a natural`() {
        val s = AccidentalState(KeySignature(-1))
        assertEquals(0, s.accidentalFor(Pitch(Step.B, 4)))
    }
}
