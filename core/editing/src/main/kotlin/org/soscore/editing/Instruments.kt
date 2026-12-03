package org.soscore.editing

import org.soscore.model.Clef

/**
 * An instrument a new score can be for: its [name], the [abbreviation] on later lines, a clef for each staff, and the
 * General MIDI instrument it's played with ([midiProgram], from 0).
 */
data class Instrument(val name: String, val abbreviation: String, val clefs: List<Clef>, val midiProgram: Int)

/**
 * The instruments a new score can be for. Only instruments written at the pitch they sound are listed, because
 * transposition is deferred: a clarinet in B flat, a trumpet, a horn, the saxophones, guitar and double bass come
 * with it.
 */
object Instruments {
    val PIANO = Instrument("Piano", "Pno.", listOf(Clef.TREBLE, Clef.BASS), midiProgram = 0)

    // Choir aahs: General MIDI has no single sung voice that sounds like one.
    val VOICE = Instrument("Voice", "Vo.", listOf(Clef.TREBLE), midiProgram = 52)
    val FLUTE = Instrument("Flute", "Fl.", listOf(Clef.TREBLE), midiProgram = 73)
    val OBOE = Instrument("Oboe", "Ob.", listOf(Clef.TREBLE), midiProgram = 68)
    val BASSOON = Instrument("Bassoon", "Bsn.", listOf(Clef.BASS), midiProgram = 70)
    val TROMBONE = Instrument("Trombone", "Tbn.", listOf(Clef.BASS), midiProgram = 57)
    val TUBA = Instrument("Tuba", "Tba.", listOf(Clef.BASS), midiProgram = 58)
    val VIOLIN = Instrument("Violin", "Vln.", listOf(Clef.TREBLE), midiProgram = 40)
    val VIOLA = Instrument("Viola", "Vla.", listOf(Clef.ALTO), midiProgram = 41)
    val CELLO = Instrument("Cello", "Vc.", listOf(Clef.BASS), midiProgram = 42)
    val HARP = Instrument("Harp", "Hp.", listOf(Clef.TREBLE, Clef.BASS), midiProgram = 46)

    /** Every instrument: piano and voice first, as the most used, then woodwind, brass, harp and strings. */
    val ALL = listOf(PIANO, VOICE, FLUTE, OBOE, BASSOON, TROMBONE, TUBA, HARP, VIOLIN, VIOLA, CELLO)
}
