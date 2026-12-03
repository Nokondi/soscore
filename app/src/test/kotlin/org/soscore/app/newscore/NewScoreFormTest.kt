package org.soscore.app.newscore

import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test
import org.soscore.editing.Instruments
import org.soscore.model.Duration
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.NoteValue
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** The New Score form's list of instruments, what it says, and what it checks before making a score. */
class NewScoreFormTest {
    @Test
    fun `untouched, it makes a 16-measure piano score with no title or tempo`() {
        val new = assertNotNull(NewScoreForm().result())
        assertEquals(listOf(Instruments.PIANO), new.instruments)
        assertEquals(16, new.measures)
        assertNull(new.tempo)
        assertEquals("", new.title)
    }

    @Test
    fun `instruments are added, moved and taken off, but never the last one`() {
        val form = NewScoreForm()
        form.add(Instruments.VIOLIN)
        form.add(Instruments.VIOLIN)
        assertEquals(listOf("Piano", "Violin 1", "Violin 2"), form.names)
        form.move(0, 1)
        assertEquals(listOf("Violin 1", "Piano", "Violin 2"), form.names)
        // Not past the top or the bottom.
        form.move(0, -1)
        form.move(2, 1)
        assertEquals(listOf("Violin 1", "Piano", "Violin 2"), form.names)
        form.remove(0)
        form.remove(0)
        form.remove(0)
        assertEquals(listOf("Violin"), form.names)
    }

    @Test
    fun `the summary lists the instruments from the top`() {
        val form = NewScoreForm()
        assertEquals("Instrument: Piano.", form.summary)
        form.add(Instruments.VIOLIN)
        form.add(Instruments.CELLO)
        assertEquals("Instruments, from the top: Piano, Violin and Cello.", form.summary)
    }

    @Test
    fun `a tempo's speed is counted in the time signature's beat`() {
        val form = NewScoreForm()
        assertEquals("quarter notes", form.beatName)
        form.time = TimeSignature(6, 8)
        assertEquals("dotted quarter notes", form.beatName)
        form.tempoText = " Allegro "
        form.speed = "120"
        val tempo = assertNotNull(form.result()?.tempo)
        assertEquals("Allegro", tempo.text)
        assertEquals(Duration(NoteValue.QUARTER, dots = 1), tempo.beat)
        assertEquals(120, tempo.perMinute)
    }

    @Test
    fun `tempo text alone makes a mark with no speed`() {
        val form = NewScoreForm()
        form.tempoText = "Andante"
        val tempo = assertNotNull(form.result()?.tempo)
        assertNull(tempo.perMinute)
    }

    @Test
    fun `a wrong speed or number of measures is said, and cleared when it's changed`() {
        val form = NewScoreForm()
        form.speed = "fast"
        assertNull(form.result())
        assertEquals(FormField.SPEED, form.error?.field)
        form.speed = "100"
        form.edited(FormField.SPEED)
        assertNull(form.error)
        form.measures = "0"
        assertNull(form.result())
        assertEquals("The number of measures must be from 1 to 999.", form.error?.reason)
        form.measures = "1000"
        assertNull(form.result())
        form.measures = " 12 "
        assertEquals(12, form.result()?.measures)
        assertNull(form.error)
    }

    @Test
    fun `everything filled in, and what's wrong, is kept when the screen is recreated`() {
        val form = NewScoreForm()
        form.title = "Duet"
        form.composer = "A. Composer"
        form.add(Instruments.VIOLIN)
        form.move(1, -1)
        form.key = KeySignature(-3, KeyMode.MINOR)
        form.time = TimeSignature(2, 2, TimeSymbol.CUT)
        form.tempoText = "Andante"
        form.speed = "72"
        form.measures = "0"
        assertNull(form.result())

        val saved = assertNotNull(with(NewScoreForm.Saver) { SaverScope { true }.save(form) })
        val back = assertNotNull(NewScoreForm.Saver.restore(saved))
        assertEquals("Duet", back.title)
        assertEquals("A. Composer", back.composer)
        assertEquals(form.instruments.map { it.id to it.instrument }, back.instruments.map { it.id to it.instrument })
        assertEquals(form.key, back.key)
        assertEquals(form.time, back.time)
        assertEquals("Andante", back.tempoText)
        assertEquals("72", back.speed)
        assertEquals("0", back.measures)
        assertEquals(FormField.MEASURES, back.error?.field)
        assertEquals(form.error?.reason, back.error?.reason)
        // A new instrument still gets an id of its own.
        back.add(Instruments.CELLO)
        assertEquals(3, back.instruments.map { it.id }.distinct().size)
    }
}
