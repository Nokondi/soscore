package org.soscore.app.sample

import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/**
 * A hard-coded score for the Phase 0 rendering trial. It exercises clefs, key and time
 * changes, chords, seconds, accidentals, dots, ledger lines and rests.
 */
object SampleScore {

    fun create(): Score {
        val measures = listOf(
            m("D5q F#5e G5e A5q. B5e", clef = Clef.TREBLE, key = KeySignature(2), time = TimeSignature(4, 4)),
            m("A5h C6q B5q"),
            m("D4+F#4+A4q G4+A4q rq C#5e Cn5e"),
            m("E5w"),
            m("F#4s G4s A4s B4s C#5e D5e E5q rq"),
            m("A3q B3q C#4h"),
            m("D5q. C#5e B4e A4e G4e F#4e"),
            m("rw"),
            m("D3q F#3q A3q D4q", clef = Clef.BASS),
            m("G2h. rq"),
            m("E3q G3e B3e C#4q", time = TimeSignature(3, 4)),
            m("D4h.", clef = Clef.TREBLE),
            m("Bb4q Eb5q G5q", key = KeySignature(-3)),
            m("Ab4q. Bb4e C5q"),
            m("F4+Ab4+C5q En5q rq"),
            m("Eb5h."),
        )
        return Score(
            ScoreMetadata(title = "Rendering Trial", subtitle = "Phase 0", composer = "soscore"),
            listOf(Part(ElementId.random(), "Piano", measures)),
        )
    }

    private fun m(notes: String, clef: Clef? = null, key: KeySignature? = null, time: TimeSignature? = null) =
        Measure.singleStaff(ElementId.random(), parseEvents(notes), clef, key, time)

    /**
     * Parses a compact note list such as `"C#5q. D5e+F5e rq"`.
     * Each token is a pitch (letter, optional `#`, `##`, `b`, `bb` or `n`, octave) or `r` for a rest,
     * then a duration letter (w h q e s t) and optional dots. Join pitches with `+` for a chord;
     * the duration is read from the last pitch.
     */
    fun parseEvents(text: String): List<Event> = text.trim().split(Regex("\\s+")).map { token ->
        val durMatch = DURATION.find(token) ?: error("no duration in '$token'")
        val duration = Duration(NOTE_VALUES.getValue(durMatch.groupValues[1]), durMatch.groupValues[2].length)
        val body = token.removeSuffix(durMatch.value)
        if (body == "r") {
            RestEvent(ElementId.random(), duration)
        } else {
            NoteEvent(ElementId.random(), body.split("+").map { Note(parsePitch(it, token)) }, duration)
        }
    }

    private fun parsePitch(text: String, token: String): Pitch {
        val match = PITCH.matchEntire(text) ?: error("bad pitch '$text' in '$token'")
        val (step, accidental, octave) = match.destructured
        return Pitch(Step.valueOf(step), octave.toInt(), ACCIDENTALS.getValue(accidental))
    }

    private val DURATION = Regex("([whqest])(\\.{0,2})$")
    private val PITCH = Regex("^([A-G])(##|bb|#|b|n|)(-?\\d)(?:[whqest]\\.{0,2})?$")
    private val NOTE_VALUES = mapOf(
        "w" to NoteValue.WHOLE,
        "h" to NoteValue.HALF,
        "q" to NoteValue.QUARTER,
        "e" to NoteValue.EIGHTH,
        "s" to NoteValue.SIXTEENTH,
        "t" to NoteValue.THIRTY_SECOND,
    )
    private val ACCIDENTALS = mapOf(
        "bb" to Pitch.DOUBLE_FLAT,
        "b" to Pitch.FLAT,
        "" to Pitch.NATURAL,
        "n" to Pitch.NATURAL,
        "#" to Pitch.SHARP,
        "##" to Pitch.DOUBLE_SHARP,
    )
}
