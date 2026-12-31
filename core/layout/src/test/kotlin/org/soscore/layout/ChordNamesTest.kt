package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Step

/** Chord symbols in words, as a musician reads them aloud, never in symbols. */
class ChordNamesTest {
    private fun chord(kind: ChordKind, root: ChordNote = ChordNote(Step.C)) = ChordSymbol(root, kind)

    @Test
    fun `every kind is spoken in words`() {
        val spoken = mapOf(
            ChordKind.MAJOR to "C major",
            ChordKind.MINOR to "C minor",
            ChordKind.AUGMENTED to "C augmented",
            ChordKind.DIMINISHED to "C diminished",
            ChordKind.DOMINANT to "C seven",
            ChordKind.MAJOR_SEVENTH to "C major seven",
            ChordKind.MINOR_SEVENTH to "C minor seven",
            ChordKind.DIMINISHED_SEVENTH to "C diminished seven",
            ChordKind.AUGMENTED_SEVENTH to "C augmented seven",
            ChordKind.HALF_DIMINISHED to "C half-diminished",
            ChordKind.MAJOR_MINOR to "C minor major seven",
            ChordKind.MAJOR_SIXTH to "C six",
            ChordKind.MINOR_SIXTH to "C minor six",
            ChordKind.DOMINANT_NINTH to "C nine",
            ChordKind.MAJOR_NINTH to "C major nine",
            ChordKind.MINOR_NINTH to "C minor nine",
            ChordKind.DOMINANT_11TH to "C eleven",
            ChordKind.MAJOR_11TH to "C major eleven",
            ChordKind.MINOR_11TH to "C minor eleven",
            ChordKind.DOMINANT_13TH to "C thirteen",
            ChordKind.MAJOR_13TH to "C major thirteen",
            ChordKind.MINOR_13TH to "C minor thirteen",
            ChordKind.SUSPENDED_SECOND to "C suspended two",
            ChordKind.SUSPENDED_FOURTH to "C suspended four",
            ChordKind.NEAPOLITAN to "C Neapolitan sixth",
            ChordKind.ITALIAN to "C Italian sixth",
            ChordKind.FRENCH to "C French sixth",
            ChordKind.GERMAN to "C German sixth",
            ChordKind.PEDAL to "C pedal",
            ChordKind.POWER to "C five",
            ChordKind.TRISTAN to "C Tristan chord",
            ChordKind.OTHER to "C chord",
        )
        assertEquals(ChordKind.entries.toSet() - ChordKind.NONE, spoken.keys)
        for ((kind, words) in spoken) assertEquals(words, ChordNames.of(chord(kind)), "$kind")
        assertEquals("no chord", ChordNames.of(ChordSymbol(null, ChordKind.NONE, "N.C.")))
        // A kind the file names only by its text is said by it.
        assertEquals("C 7sus", ChordNames.of(ChordSymbol(ChordNote(Step.C), ChordKind.OTHER, "7sus")))
    }

    @Test
    fun `roots, added and altered notes, inversions and a slash chord's bass are said in words`() {
        val bbm7b5 = ChordSymbol(
            ChordNote(Step.B, -1),
            ChordKind.MINOR_SEVENTH,
            "m7",
            listOf(ChordDegree(5, -1, DegreeChange.ALTER)),
            ChordNote(Step.F),
        )
        assertEquals("B flat minor seven, flat five, over F", ChordNames.of(bbm7b5))
        assertEquals("chord symbol, B flat minor seven, flat five, over F", Descriptions.direction(bbm7b5))
        val added = ChordSymbol(
            ChordNote(Step.F, 1),
            ChordKind.MAJOR,
            degrees = listOf(ChordDegree(9), ChordDegree(9, -1), ChordDegree(3, change = DegreeChange.SUBTRACT)),
        )
        assertEquals("F sharp major, add nine, add flat nine, no three", ChordNames.of(added))
        assertEquals(
            "G seven, sharp nine",
            ChordNames.of(
                ChordSymbol(
                    ChordNote(Step.G),
                    ChordKind.DOMINANT,
                    degrees = listOf(ChordDegree(9, 1, DegreeChange.ALTER)),
                ),
            ),
        )
        assertEquals(
            "C major, first inversion",
            ChordNames.of(ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR, inversion = 1)),
        )
    }

    @Test
    fun `the note A in a chord symbol is read as the letter, before its kind and as a bass`() {
        for (kind in listOf(
            ChordKind.DOMINANT,
            ChordKind.MINOR_SEVENTH,
            ChordKind.SUSPENDED_FOURTH,
            ChordKind.DIMINISHED,
        )) {
            val spoken = Descriptions.spoken(ChordNames.of(chord(kind, ChordNote(Step.A))))
            assertTrue(spoken.startsWith("A​ "), spoken)
        }
        val overA = Descriptions.spoken("chord symbol, F major, over A, beat 1, measure 1")
        assertTrue("over A​," in overA, overA)
        // An article stays as it was.
        assertEquals("A note here would be", Descriptions.spoken("A note here would be"))
    }
}
