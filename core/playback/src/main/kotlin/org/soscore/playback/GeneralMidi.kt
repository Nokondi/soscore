package org.soscore.playback

import org.soscore.model.Part

/**
 * The General MIDI instrument a part is played with (0, a piano, to 127): the one it names ([Part.midiProgram], from
 * the New Score form or a MusicXML file), or one its name suggests ("Violin 2", "Violoncello"), or a piano.
 */
object GeneralMidi {
    const val PIANO = 0

    /**
     * Words in part names, and their instruments, looked for at the start of a word, the first found counting: so
     * those that hold another (contrabassoon, english horn) come before it. A plain "bass" is left out, as it's as
     * often a voice as a double bass.
     */
    private val NAMES = listOf(
        "piano" to 0,
        "harpsichord" to 6,
        "celesta" to 8,
        "glockenspiel" to 9,
        "vibraphone" to 11,
        "marimba" to 12,
        "xylophone" to 13,
        "organ" to 19,
        "accordion" to 21,
        "harmonica" to 22,
        "guitar" to 24,
        "contrabassoon" to 70,
        "double bass" to 43,
        "contrabass" to 43,
        "violin" to 40,
        "viola" to 41,
        "violoncello" to 42,
        "cello" to 42,
        "harp" to 46,
        "timpani" to 47,
        "trumpet" to 56,
        "trombone" to 57,
        "tuba" to 58,
        "english horn" to 69,
        "cor anglais" to 69,
        "horn" to 60,
        "saxophone" to 65,
        "sax" to 65,
        "oboe" to 68,
        "bassoon" to 70,
        "clarinet" to 71,
        "piccolo" to 72,
        "flute" to 73,
        "recorder" to 74,
        // Voices last, as "alto" and "tenor" also name instruments: an alto saxophone is a saxophone.
        "choir" to 52,
        "voice" to 52,
        "soprano" to 52,
        "mezzo" to 52,
        "alto" to 52,
        "tenor" to 52,
        "baritone" to 52,
    )

    /** The instrument [part] is played with. */
    fun programFor(part: Part): Int = part.midiProgram ?: byName(part.name) ?: PIANO

    /** The instrument a part named [name] suggests, or null. */
    fun byName(name: String): Int? {
        val words = " " + name.lowercase().replace(Regex("[^\\p{L}]+"), " ").trim()
        return NAMES.firstOrNull { (word, _) -> words.contains(" $word") }?.second
    }
}
