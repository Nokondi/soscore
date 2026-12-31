package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.layout.ChordTyping.Read
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Step

/** Chord symbols typed as they're written, read into the model, and written back the same way. */
class ChordTypingTest {
    private fun chord(text: String): ChordSymbol = when (val read = ChordTyping.read(text)) {
        is Read.Chord -> read.chord
        else -> error("\"$text\" wasn't read: $read")
    }

    private fun refused(text: String): String = (ChordTyping.read(text) as Read.Unreadable).reason

    private val c = ChordNote(Step.C)

    @Test
    fun `a slash chord with its root's flat, its kind and its bass`() {
        assertEquals(
            ChordSymbol(ChordNote(Step.B, -1), ChordKind.HALF_DIMINISHED, bass = ChordNote(Step.F)),
            chord("Bbm7b5/F"),
        )
        assertEquals(ChordSymbol(ChordNote(Step.F, 1), ChordKind.MAJOR_MINOR), chord("F#m(maj7)"))
        assertEquals(ChordSymbol(ChordNote(Step.E, -2), ChordKind.MAJOR), chord("Ebb"))
        assertEquals(ChordSymbol(ChordNote(Step.A), ChordKind.MINOR_SEVENTH), chord("am7"))
        assertEquals(ChordSymbol(null, ChordKind.NONE), chord("N.C."))
        assertEquals(ChordSymbol(null, ChordKind.NONE), chord("nc"))
        assertEquals(Read.Empty, ChordTyping.read("  "))
    }

    @Test
    fun `each kind's usual spellings`() {
        val spellings = mapOf(
            ChordKind.MAJOR_SEVENTH to listOf("Cmaj7", "CMaj7", "CM7", "CΔ7", "CΔ"),
            ChordKind.MINOR to listOf("Cm", "Cmin", "C-", "Cmi"),
            ChordKind.MINOR_SEVENTH to listOf("Cm7", "Cmin7", "C-7"),
            ChordKind.DIMINISHED to listOf("Cdim", "C°", "Co"),
            ChordKind.DIMINISHED_SEVENTH to listOf("Cdim7", "C°7", "Co7"),
            ChordKind.HALF_DIMINISHED to listOf("Cm7b5", "Cø", "Cø7", "C-7b5", "Cm7♭5"),
            ChordKind.AUGMENTED to listOf("C+", "Caug"),
            ChordKind.SUSPENDED_FOURTH to listOf("Csus4", "Csus", "CSUS4"),
            ChordKind.SUSPENDED_SECOND to listOf("Csus2"),
            ChordKind.POWER to listOf("C5"),
        )
        for ((kind, texts) in spellings) {
            for (text in texts) assertEquals(ChordSymbol(c, kind), chord(text), text)
        }
    }

    @Test
    fun `alterations after the kind alter it, add adds a note, and no leaves one out`() {
        assertEquals(
            ChordSymbol(c, ChordKind.DOMINANT, degrees = listOf(ChordDegree(9, 1, DegreeChange.ALTER))),
            chord("C7#9"),
        )
        assertEquals(
            ChordSymbol(
                c,
                ChordKind.DOMINANT,
                degrees = listOf(ChordDegree(9, -1, DegreeChange.ALTER), ChordDegree(11, 1, DegreeChange.ALTER)),
            ),
            chord("C7(b9,#11)"),
        )
        assertEquals(ChordSymbol(c, ChordKind.MAJOR, degrees = listOf(ChordDegree(9))), chord("Cadd9"))
        assertEquals(ChordSymbol(c, ChordKind.MAJOR_SIXTH, degrees = listOf(ChordDegree(9))), chord("C6/9"))
        assertEquals(
            ChordSymbol(c, ChordKind.MAJOR, degrees = listOf(ChordDegree(3, 0, DegreeChange.SUBTRACT))),
            chord("Cno3"),
        )
    }

    @Test
    fun `every kind is typed back as it's read`() {
        val sharp = ChordNote(Step.F, 1)
        for (kind in ChordKind.entries - setOf(ChordKind.OTHER, ChordKind.NONE)) {
            val symbol = ChordSymbol(sharp, kind)
            assertEquals(symbol, chord(ChordTyping.typed(symbol)), ChordTyping.typed(symbol))
        }
        val full = ChordSymbol(
            ChordNote(Step.B, -1),
            ChordKind.DOMINANT,
            degrees = listOf(
                ChordDegree(5, 1, DegreeChange.ALTER),
                ChordDegree(9, 1),
                ChordDegree(3, 0, DegreeChange.SUBTRACT),
            ),
            bass = ChordNote(Step.D),
        )
        assertEquals("Bb7#5add#9no3/D", ChordTyping.typed(full))
        assertEquals(full, chord(ChordTyping.typed(full)))
        assertEquals("N.C.", ChordTyping.typed(ChordSymbol(null, ChordKind.NONE)))
        // An inversion is typed as the slash chord it's drawn as.
        assertEquals("C/E", ChordTyping.typed(ChordSymbol(c, ChordKind.MAJOR, inversion = 1)))
    }

    @Test
    fun `what can't be read is refused, saying what was understood and what to try`() {
        assertEquals("I can read B flat minor seven, but not \"x\". Try Bbm7.", refused("Bbm7x"))
        assertEquals("I can read G seven, but not \"b14\". Try G7.", refused("G7b14"))
        assertEquals("A chord symbol starts with its root, a letter from A to G, as in C, Bbm7 or G/B.", refused("H7"))
    }
}
