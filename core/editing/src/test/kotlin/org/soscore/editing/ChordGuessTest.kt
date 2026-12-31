package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.soscore.layout.ChordTyping
import org.soscore.model.NoteValue

/** Chord symbols suggested for the notes written at a beat, named as they'd be typed. */
class ChordGuessTest {
    private val n = Notation()
    private val q = NoteValue.QUARTER.ticks

    /** The chord symbol suggested for the chord [notes] ("C4+E4+G4"), as typed, or null. */
    private fun guess(notes: String): String? =
        ChordGuess.at(n.score("${notes}w"), ChordPlace(0, 0, 0, 0))?.let(ChordTyping::typed)

    @Test
    fun `triads, sevenths, sixths, suspensions and ninths are named from their notes`() {
        assertEquals("C", guess("C4+E4+G4"))
        assertEquals("Am", guess("A3+C4+E4"))
        assertEquals("Bdim", guess("B3+D4+F4"))
        assertEquals("C+", guess("C4+E4+G#4"))
        assertEquals("Dsus4", guess("D4+G4+A4"))
        assertEquals("G7", guess("G3+B3+D4+F4"))
        assertEquals("Fmaj7", guess("F3+A3+C4+E4"))
        assertEquals("Dm7", guess("D4+F4+A4+C5"))
        assertEquals("Bm7b5", guess("B3+D4+F4+A4"))
        assertEquals("C6", guess("C4+E4+G4+A4"))
        assertEquals("Cadd9", guess("C4+E4+G4+D5"))
        assertEquals("G9", guess("G3+B3+D4+F4+A4"))
    }

    @Test
    fun `the notes' own spellings name the chord, over the lowest note if it isn't the root`() {
        assertEquals("Eb", guess("Eb4+G4+Bb4"))
        assertEquals("F#", guess("F#4+A#4+C#5"))
        assertEquals("C/E", guess("E3+G3+C4"))
        assertEquals("C6", guess("C3+E3+G3+A3"))
        assertEquals("Am7", guess("A2+C3+E3+G3"))
    }

    @Test
    fun `a seventh without its fifth is still named, but other intervals and single notes aren't`() {
        assertEquals("C7", guess("C4+E4+Bb4"))
        assertNull(guess("C4+G4"))
        assertNull(guess("C4"))
        assertNull(guess("C4+Db4+D4"))
    }

    @Test
    fun `a grand staff's hands are heard together, and a broken chord across the beat`() {
        val grand = n.score("E4+G4h A4+C5h | C3h F2h")
        assertEquals("C", ChordGuess.at(grand, ChordPlace(0, 0, 0, 0))?.let(ChordTyping::typed))
        assertEquals("F", ChordGuess.at(grand, ChordPlace(0, 1, 0, 2 * q))?.let(ChordTyping::typed))
        val broken = n.score("C4s E4s G4s E4s D4q D4h")
        assertEquals("C", ChordGuess.at(broken, ChordPlace(0, 0, 0, 0))?.let(ChordTyping::typed))
        assertNull(ChordGuess.at(broken, ChordPlace(0, 0, 0, q)))
    }

    @Test
    fun `a chord held from the beat before isn't suggested again`() {
        val held = n.score("C4+E4+G4h D4q E4q | C3w")
        assertEquals("C", ChordGuess.at(held, ChordPlace(0, 0, 0, 0))?.let(ChordTyping::typed))
        assertNull(ChordGuess.at(held, ChordPlace(0, 0, 0, q)))
    }
}
