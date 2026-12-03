package org.soscore.editing

import org.soscore.model.Clef

/** An instrument a new score can be for: its [name], the [abbreviation] on later lines, and a clef for each staff. */
data class Instrument(val name: String, val abbreviation: String, val clefs: List<Clef>)

/**
 * The instruments a new score can be for. Only instruments written at the pitch they sound are listed, because
 * transposition is deferred: a clarinet in B flat, a trumpet, a horn, the saxophones, guitar and double bass come
 * with it.
 */
object Instruments {
    val PIANO = Instrument("Piano", "Pno.", listOf(Clef.TREBLE, Clef.BASS))
    val VOICE = Instrument("Voice", "Vo.", listOf(Clef.TREBLE))
    val FLUTE = Instrument("Flute", "Fl.", listOf(Clef.TREBLE))
    val OBOE = Instrument("Oboe", "Ob.", listOf(Clef.TREBLE))
    val BASSOON = Instrument("Bassoon", "Bsn.", listOf(Clef.BASS))
    val TROMBONE = Instrument("Trombone", "Tbn.", listOf(Clef.BASS))
    val TUBA = Instrument("Tuba", "Tba.", listOf(Clef.BASS))
    val VIOLIN = Instrument("Violin", "Vln.", listOf(Clef.TREBLE))
    val VIOLA = Instrument("Viola", "Vla.", listOf(Clef.ALTO))
    val CELLO = Instrument("Cello", "Vc.", listOf(Clef.BASS))
    val HARP = Instrument("Harp", "Hp.", listOf(Clef.TREBLE, Clef.BASS))

    /** Every instrument: piano and voice first, as the most used, then woodwind, brass, harp and strings. */
    val ALL = listOf(PIANO, VOICE, FLUTE, OBOE, BASSOON, TROMBONE, TUBA, HARP, VIOLIN, VIOLA, CELLO)
}
